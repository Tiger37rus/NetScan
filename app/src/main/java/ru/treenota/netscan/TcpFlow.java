package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.sum;
import static ru.treenota.netscan.Dhcp.word;

/** Compact TCP client for one IPv4 connection. No Android sockets. */
final class TcpFlow {
    static final int CLOSED=0,SYN=1,OPEN=2,FIN=3,FAILED=4;
    final byte[] local,remote;
    final int sport,dport;
    int mss;
    int state=CLOSED;
    String error="";
    int retx,dupAcks;
    long rttNs,rxBytes,txBytes,ackedBytes;
    boolean countOnly;
    // sndNxt includes queued bytes. sentEdge only includes bytes actually put on the wire.
    private long sndUna,sndNxt,sentEdge,rcvNxt,peerWnd=65535;
    private boolean ackPending,canDelay;
    private long ackAt;
    int badChecksums,outOfOrder,receivedSegments;
    private byte[] zeros;
    private static final byte[] EMPTY=new byte[0];
    private int cwnd=10,credit;
    private int peerMss=1460,peerScale,ourScale=2,ipId=1;
    private long synAt,rtoNs=400_000_000L,lastSend;
    private final List<Seg> flight=new ArrayList<>();
    private final List<Hold> later=new ArrayList<>();
    private final List<byte[]> inbox=new ArrayList<>();
    private int inboxAt;
    private boolean finSent,peerFin;
    private static final class Seg { long seq,sent; byte[] data; int flags,tries; }
    private static final class Hold { long seq; byte[] data; int flags; }
    TcpFlow(byte[] local,byte[] remote,int sport,int dport,int mtu){
        this.local=local.clone();this.remote=remote.clone();
        this.sport=sport;this.dport=dport;
        this.mss=Math.max(536,Math.min(1460,(mtu<=0?1500:mtu)-40));
    }
    void connect(long now,long seq){
        sndUna=sndNxt=seq&0xffffffffL;
        state=SYN;synAt=now;error="";
    }
    List<byte[]> tick(long now){
        List<byte[]> out=new ArrayList<>();
        tick(now,out);
        return out;
    }
    void tick(long now,List<byte[]> out){
        if(state==CLOSED || state==FAILED)return;
        if(state==SYN){
            if(now-synAt>=rtoNs){
                if(retx>=4){fail("Сервер не ответил на TCP.");return;}
                retx++;rtoNs=Math.min(2_000_000_000L,rtoNs*2);synAt=now;
                out.add(synPacket());
            }else if(sndNxt==sndUna){
                out.add(synPacket());
                sentEdge=sndNxt=(sndUna+1)&0xffffffffL;
            }
            return;
        }
        if(state==OPEN || state==FIN){
            retransmit(now,out);
            if(state==FIN && !finSent && flight.isEmpty()){
                out.add(segment(0x11,sndNxt,new byte[0]));
                finSent=true;sentEdge=sndNxt=(sndNxt+1)&0xffffffffL;
            }
        }
    }
    void input(byte[] ip,int n,long now){
        if(ip==null || n<40 || n>ip.length || state==CLOSED || state==FAILED)return;
        int ihl=(ip[0]&15)*4;
        if((ip[0]&0xf0)!=0x40 || ip[9]!=6 || ihl<20 || ihl+20>n)return;
        for(int i=0;i<4;i++)if(ip[12+i]!=remote[i] || ip[16+i]!=local[i])return;
        int total=word(ip,2);
        if(total>n || (word(ip,6)&0x3fff)!=0)return;
        if(total<ihl+20)return;
        if(word(ip,ihl)!=dport || word(ip,ihl+2)!=sport)return;
        int thl=((ip[ihl+12]>>4)&15)*4;
        if(thl<20 || ihl+thl>total)return;
        if(checksum(ip,ihl,total-ihl)!=0xffff){badChecksums++;return;}
        int flags=ip[ihl+13]&255;
        long seq=u32(ip,ihl+4),ack=u32(ip,ihl+8);
        int wnd=word(ip,ihl+14);
        if((flags&4)!=0){fail("Сервер сбросил TCP.");return;}
        if(state==SYN){
            if((flags&0x12)!=0x12 || ack!=sndNxt)return;
            parseOptions(ip,ihl+20,ihl+thl);
            rcvNxt=(seq+1)&0xffffffffL;
            sndUna=ack;ackPending=true;
            rttNs=Math.max(1,now-synAt);
            rtoNs=Math.max(200_000_000L,rttNs*3);
            peerWnd=wnd;
            state=OPEN;
            return;
        }
        if((flags&0x10)!=0){
            long newWnd=((long)wnd)<<peerScale;
            acked(ack,now,total==ihl+thl && newWnd==peerWnd);
            peerWnd=newWnd;
        }
        int dataAt=ihl+thl,dataLen=total-dataAt;
        if(dataLen>0 || (flags&1)!=0){
            if(dataLen>0)receivedSegments++;
            if(seq!=rcvNxt)outOfOrder++;
            // Only a first, in-order data segment can wait for a cumulative ACK.
            canDelay=countOnly && !ackPending && seq==rcvNxt && later.isEmpty() && (flags&1)==0;
            ackPending=true;ackAt=now;
            if(seq!=rcvNxt && ahead(rcvNxt,seq)){
                long overlap=(rcvNxt-seq)&0xffffffffL;
                if(overlap>dataLen)return;
                dataAt+=(int)overlap;dataLen-=(int)overlap;seq=rcvNxt;
            }
            if(seq==rcvNxt){
                take(ip,dataAt,dataLen,flags);
                if(!later.isEmpty())drain();
            }else if(ahead(seq,rcvNxt) && later.size()<48){
                for(Hold h:later)if(h.seq==seq)return;
                Hold hold=new Hold();hold.seq=seq;hold.flags=flags;
                hold.data=dataLen>0?Arrays.copyOfRange(ip,dataAt,dataAt+dataLen):new byte[0];
                later.add(hold);
            }
        }
    }
    byte[] ackPacket(){return ackPacket(false,0);}
    byte[] ackPacket(boolean pair,long now){
        if(pair && canDelay && now-ackAt<2_000_000L)return null;
        if(!ackPending || (state!=OPEN && state!=FIN))return null;
        ackPending=false;canDelay=false;
        return segment(0x10,sentEdge,null);
    }
    byte[] resetPacket(){return state==OPEN || state==FIN?segment(0x14,sentEdge,null):null;}
    int room(){return Math.max(0,Math.min(cwnd,(int)(peerWnd/mss))-flight.size());}
    boolean pending(){return !flight.isEmpty();}
    void send(byte[] data){
        if(state!=OPEN || data==null || data.length==0)return;
        int queued=0;
        for(Seg seg:flight)queued+=seg.data.length;
        if(queued>=128*mss)return;
        int at=0;
        while(at<data.length){
            int n=Math.min(mss,data.length-at);
            enqueue(Arrays.copyOfRange(data,at,at+n));
            at+=n;
        }
    }
    private void enqueue(byte[] payload){
        Seg seg=new Seg();
        seg.seq=sndNxt;seg.flags=0x18;seg.data=payload;
        flight.add(seg);sndNxt=(sndNxt+payload.length)&0xffffffffL;
    }
    // Upload payloads are immutable. A partial ACK replaces only that segment's slice.
    void sendTestData(int limit){
        if(state!=OPEN || !countOnly)return;
        int count=Math.min(limit,room());
        if(count<=0)return;
        if(zeros==null || zeros.length!=mss)zeros=new byte[mss];
        for(int i=0;i<count;i++)enqueue(zeros);
    }
    void flush(long now,List<byte[]> out){
        if(state!=OPEN && state!=FIN || sentEdge==sndNxt)return;
        long window=Math.min(peerWnd,cwnd*(long)mss);
        for(Seg seg:flight){
            if(seg.sent!=0)continue;
            long used=(seg.seq-sndUna)&0xffffffffL;
            if(used+seg.data.length>window)break;
            out.add(segment(seg.flags,seg.seq,seg.data));
            seg.sent=now;seg.tries=1;lastSend=now;
            txBytes+=seg.data.length;sentEdge=(seg.seq+seg.data.length)&0xffffffffL;
            if(out.size()>=24)break;
        }
    }
    int read(byte[] dst){
        if(dst==null || inbox.isEmpty())return 0;
        int n=0;
        while(n<dst.length && inboxAt<inbox.size()){
            byte[] part=inbox.get(inboxAt);
            int take=Math.min(part.length,dst.length-n);
            System.arraycopy(part,0,dst,n,take);
            n+=take;
            if(take==part.length){inboxAt++;}
            else{inbox.set(inboxAt,Arrays.copyOfRange(part,take,part.length));break;}
        }
        if(inboxAt>0){inbox.subList(0,inboxAt).clear();inboxAt=0;}
        return n;
    }
    int available(){
        int n=0;for(byte[] part:inbox)n+=part.length;return n;
    }
    void close(){if(state==OPEN)state=FIN;}
    void abort(){state=CLOSED;flight.clear();later.clear();inbox.clear();}
    boolean finished(){return state==CLOSED || state==FAILED || (finSent && peerFin && flight.isEmpty());}
    private void take(byte[] ip,int at,int len,int flags){
        if(len>0){
            rxBytes+=len;
            if(!countOnly){
                if(rxBytes>131072){fail("Слишком большой ответ iPerf3");return;}
                inbox.add(Arrays.copyOfRange(ip,at,at+len));
            }
            rcvNxt=(rcvNxt+len)&0xffffffffL;
        }
        if((flags&1)!=0){peerFin=true;rcvNxt=(rcvNxt+1)&0xffffffffL;if(state==OPEN)state=FIN;}
    }
    private void drain(){
        boolean again=true;
        while(again){
            again=false;
            Iterator<Hold> it=later.iterator();
            while(it.hasNext()){
                Hold hold=it.next();
                if(ahead(hold.seq,rcvNxt))continue;
                it.remove();
                long skip=(rcvNxt-hold.seq)&0xffffffffL;
                if(skip<=hold.data.length){
                    take(hold.data,(int)skip,hold.data.length-(int)skip,hold.flags);
                    again=true;break;
                }
            }
        }
    }
    private void acked(long ack,long now,boolean pureAck){
        if(ahead(ack,sentEdge))return;
        if(ack==sndUna){
            if(pureAck && !flight.isEmpty() && flight.get(0).sent!=0 && ++dupAcks==3){
                flight.get(0).sent=now-rtoNs;
            }
            return;
        }
        if(!ahead(ack,sndUna))return;
        dupAcks=0;
        ackedBytes+=((ack-sndUna)&0xffffffffL)-(finSent && ack==sentEdge?1:0);
        sndUna=ack;
        while(!flight.isEmpty()){
            Seg seg=flight.get(0);
            if(!ahead(ack,seg.seq))break;
            int delta=(int)((ack-seg.seq)&0xffffffffL);
            if(delta<seg.data.length){
                seg.data=Arrays.copyOfRange(seg.data,delta,seg.data.length);seg.seq=ack;break;
            }
            flight.remove(0);
            if(cwnd<128 && (cwnd<32 || ++credit>=cwnd)){cwnd++;credit=0;}
        }
        if(rttNs==0)rttNs=Math.max(1,now-lastSend);
    }
    private void retransmit(long now,List<byte[]> out){
        for(Seg seg:flight){
            if(seg.sent==0 || now-seg.sent<rtoNs)return;
            if(seg.tries>=6){fail("TCP не дождался подтверждения.");return;}
            out.add(segment(seg.flags,seg.seq,seg.data));
            seg.sent=now;seg.tries++;retx++;cwnd=Math.max(2,cwnd/2);credit=0;
            rtoNs=Math.min(2_000_000_000L,rtoNs*2);
            break;
        }
    }
    private byte[] synPacket(){
        byte[] opt=new byte[]{2,4,(byte)(mss>>>8),(byte)mss,1,3,3,(byte)ourScale};
        return packet(0x02,sndUna,0,opt,new byte[0]);
    }
    private byte[] segment(int flags,long seq,byte[] data){
        return packet(flags,seq,rcvNxt,null,data==null?EMPTY:data);
    }
    private byte[] packet(int flags,long seq,long ack,byte[] opt,byte[] data){
        int thl=20+(opt==null?0:opt.length);
        byte[] ip=new byte[20+thl+data.length];
        ip[0]=0x45;put(ip,2,ip.length);put(ip,4,ipId++&0xffff);ip[6]=0x40;ip[8]=64;ip[9]=6;
        System.arraycopy(local,0,ip,12,4);System.arraycopy(remote,0,ip,16,4);
        put(ip,10,0);put(ip,10,~sum(ip,0,20,0)&0xffff);
        put(ip,20,sport);put(ip,22,dport);
        put32(ip,24,seq);put32(ip,28,ack);
        ip[32]=(byte)((thl/4)<<4);ip[33]=(byte)flags;
        int wnd=65535;
        put(ip,34,wnd);
        if(opt!=null)System.arraycopy(opt,0,ip,40,opt.length);
        if(data.length>0 && data!=zeros)System.arraycopy(data,0,ip,20+thl,data.length);
        // New arrays are zero-filled. Include payload length in the pseudo-header even for zeros.
        int check=data==zeros?sum(ip,20,thl,sum(ip,12,8,6+thl+data.length)):checksum(ip,20,thl+data.length);
        put(ip,36,~check&0xffff);
        return ip;
    }
    private void parseOptions(byte[] ip,int from,int to){
        for(int i=from;i<to;){
            int kind=ip[i]&255;
            if(kind==0)break;
            if(kind==1){i++;continue;}
            if(i+1>=to)break;
            int len=ip[i+1]&255;
            if(len<2 || i+len>to)break;
            if(kind==2 && len==4)peerMss=word(ip,i+2);
            if(kind==3 && len==3)peerScale=Math.min(14,ip[i+2]&255);
            i+=len;
        }
        if(peerMss>=536)mss=Math.min(mss,peerMss);
    }
    static int checksum(byte[] ip,int off,int len){
        int seed=sum(ip,12,8,6+len);
        return sum(ip,off,len,seed);
    }
    private void fail(String why){state=FAILED;error=why;}
    private static boolean ahead(long a,long b){return ((a-b)&0xffffffffL)<0x80000000L && a!=b;}
    private static long u32(byte[] b,int i){
        return ((b[i]&255L)<<24)|((b[i+1]&255L)<<16)|((b[i+2]&255L)<<8)|(b[i+3]&255L);
    }
    private static void put32(byte[] b,int i,long v){
        b[i]=(byte)(v>>>24);b[i+1]=(byte)(v>>>16);b[i+2]=(byte)(v>>>8);b[i+3]=(byte)v;
    }
}
