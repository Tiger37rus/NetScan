package ru.treenota.netscan;
import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;

public class LanSessionTest {
    final byte[] client={2,1,2,3,4,5};
    final byte[] serverMac={2,0,0,0,0,1};
    final byte[] local={10,0,0,88};
    final byte[] gw={10,0,0,1};
    final byte[] mask={(byte)255,(byte)255,(byte)255,0};

    @After public void clean(){LinkHub.haltIo=false;LinkHub.lastJournal="";}

    Dhcp.Reply ack(long duration){
        Dhcp.Reply r=new Dhcp.Reply();
        r.type=5;r.direct=true;r.duration=duration;r.t1=duration/2;r.t2=duration*7/8;
        r.address=local.clone();r.mask=mask.clone();r.router=gw.clone();r.server=gw.clone();
        r.mac=serverMac.clone();r.dns="10.0.0.1";
        return r;
    }

    byte[] arpReply(){
        byte[] b=new byte[60];
        System.arraycopy(client,0,b,0,6);System.arraycopy(serverMac,0,b,6,6);
        put(b,12,0x0806);put(b,14,1);put(b,16,0x0800);b[18]=6;b[19]=4;put(b,20,2);
        System.arraycopy(serverMac,0,b,22,6);System.arraycopy(gw,0,b,28,4);
        System.arraycopy(client,0,b,32,6);System.arraycopy(local,0,b,38,4);
        return b;
    }

    byte[] inbound(){
        byte[] ip=new byte[20];
        ip[0]=0x45;put(ip,2,20);ip[8]=64;ip[9]=1;
        System.arraycopy(gw,0,ip,12,4);System.arraycopy(local,0,ip,16,4);
        byte[] frame=new byte[34];
        System.arraycopy(client,0,frame,0,6);System.arraycopy(serverMac,0,frame,6,6);
        put(frame,12,0x0800);System.arraycopy(ip,0,frame,14,20);
        return frame;
    }

    byte[] dhcpAck(byte[] request){
        byte[] b=request.clone();
        b[6]=serverMac[0];System.arraycopy(serverMac,0,b,6,6);
        b[26]=gw[0];b[27]=gw[1];b[28]=gw[2];b[29]=gw[3];
        put(b,24,0);put(b,24,~Dhcp.sum(b,14,20,0));
        put(b,34,67);put(b,36,68);
        b[42]=2;
        System.arraycopy(local,0,b,58,4);
        byte[] options={53,1,5,54,4,10,0,0,1,1,4,-1,-1,-1,0,3,4,10,0,0,1,6,4,10,0,0,1,51,4,0,0,0,60,-1};
        System.arraycopy(options,0,b,282,options.length);
        return b;
    }

    @Test public void arpOpensTunnelAndMovesIpv4BothWays(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        run.lan=true;
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        byte[][] inboundSeen=new byte[1][];
        long[] time={0};
        boolean[] online={false};
        run.onOnline=()->{
            online[0]=true;
            run.tunnel=new CableRun.Tunnel(){
                boolean once=true;
                public boolean ready(){return true;}
                public int read(byte[] packet){
                    if(!once)return 0;
                    once=false;
                    packet[0]=0x45;put(packet,2,40);packet[9]=6;
                    System.arraycopy(local,0,packet,12,4);
                    packet[16]=1;packet[17]=1;packet[18]=1;packet[19]=1;
                    return 40;
                }
                public void write(byte[] packet,int n){inboundSeen[0]=java.util.Arrays.copyOf(packet,n);}
            };
        };
        LanSession session=new LanSession((buf,t)->{
            time[0]+=t*1000000L;
            reads[0]++;
            if(reads[0]==1){byte[] a=arpReply();System.arraycopy(a,0,buf,0,a.length);return a.length;}
            if(online[0] && inboundSeen[0]==null){byte[] in=inbound();System.arraycopy(in,0,buf,0,in.length);return in.length;}
            if(online[0] && inboundSeen[0]!=null)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,()->time[0]);
        String result=session.open(new byte[2048],Dhcp.discover(),ack(60),client,0);
        assertTrue(online[0]);
        assertTrue(result.contains("DHCP · адрес получен"));
        assertTrue(result.contains("10.0.0.88"));
        assertTrue(result.contains("Аренда 60 с"));
        assertNotNull(inboundSeen[0]);
        assertEquals(1,inboundSeen[0][9]);
        assertTrue(sent.stream().anyMatch(f->word(f,12)==0x0806));
        assertTrue(sent.stream().anyMatch(f->word(f,12)==0x0800 && f.length>=54 && f[23]==6));
        assertEquals(7,sent.get(sent.size()-1)[284]);
        assertTrue(LinkHub.lastJournal.contains("Первый исходящий IPv4"));
        assertTrue(LinkHub.lastJournal.contains("Первый входящий IPv4"));
    }

    @Test public void cleanCancelReleasesLease(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        LanSession session=new LanSession((buf,t)->{time[0]+=t*1000000L;run.cancel();return -1;},
            q->{sent.add(q.clone());return q.length;},run,()->time[0]);
        session.open(new byte[2048],Dhcp.discover(),ack(60),client,0);
        assertEquals(7,sent.get(sent.size()-1)[284]);
        assertFalse(LinkHub.lastJournal.contains("DHCPRELEASE пропущен"));
    }

    @Test public void emergencyStopSkipsRelease(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        LinkHub.haltIo=true;
        LanSession session=new LanSession((buf,t)->{time[0]+=t*1000000L;run.cancel();return -1;},
            q->{sent.add(q.clone());return q.length;},run,()->time[0]);
        session.open(new byte[2048],Dhcp.discover(),ack(60),client,0);
        assertTrue(sent.stream().noneMatch(f->f.length>284 && f[284]==7));
        assertTrue(LinkHub.lastJournal.contains("DHCPRELEASE пропущен"));
    }

    @Test public void leaseExpiresWithoutInventedInternet(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        long[] time={0};
        boolean[] online={false};
        run.onOnline=()->online[0]=true;
        LanSession session=new LanSession((buf,t)->{time[0]+=2_000_000_000L;return -1;},
            q->q.length,run,()->time[0]);
        String result=session.open(new byte[2048],Dhcp.discover(),ack(1),client,0);
        assertTrue(result.contains("Срок аренды истёк"));
        assertFalse(online[0]);
        assertFalse(result.contains("Интернет подтверждён"));
    }

    @Test public void renewKeepsSameAddress(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        int[] reads={0};
        LanSession session=new LanSession((buf,t)->{
            time[0]+=t*1000000L;
            reads[0]++;
            byte[] last=sent.get(sent.size()-1);
            if(word(last,12)==0x0806 && word(last,20)==1){
                byte[] a=arpReply();System.arraycopy(a,0,buf,0,a.length);return a.length;
            }
            if(last.length>284 && last[284]==3){
                byte[] ack=dhcpAck(last);
                System.arraycopy(ack,0,buf,0,ack.length);
                return ack.length;
            }
            if(time[0]>3_000_000_000L)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,()->time[0]);
        Dhcp.Reply lease=ack(4);
        lease.t1=1;lease.t2=3;
        String result=session.open(new byte[2048],Dhcp.discover(),lease,client,0);
        assertTrue(result.contains("Продлений 1"));
        assertTrue(sent.stream().anyMatch(f->f.length>284 && f[284]==3));
    }

    @Test public void missingGatewayDoesNotStartSession(){
        assertEquals("Для интернета нужны маска и шлюз.",
            new LanSession((b,t)->-1,q->q.length,new CableRun(CableRun.Mode.CONNECT,s->{}),()->0)
                .open(new byte[64],Dhcp.discover(),new Dhcp.Reply(),client,0));
        Dhcp.Reply noMask=ack(60);noMask.mask=null;
        assertEquals("Для интернета нужны маска и шлюз.",
            new LanSession((b,t)->-1,q->q.length,new CableRun(CableRun.Mode.CONNECT,s->{}),()->0)
                .open(new byte[64],Dhcp.discover(),noMask,client,0));
    }

    @Test public void lostLinkKeepsLeaseAndDropsTx(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        run.link="1000 Мбит/с · Full Duplex";
        long[] time={0};
        int[] reads={0};
        int[] tunReads={0};
        run.tunnel=new CableRun.Tunnel(){
            public boolean ready(){return true;}
            public int read(byte[] packet){
                tunReads[0]++;
                packet[0]=0x45;put(packet,2,20);
                return 20;
            }
            public void write(byte[] packet,int n){}
        };
        run.phy=()->reads[0]<2?"1000 Мбит/с · Full Duplex":RtlLink.DOWN;
        LanSession session=new LanSession((buf,t)->{
            time[0]+=Math.max(1,t)*1000000L;
            reads[0]++;
            if(reads[0]==1){byte[] a=arpReply();System.arraycopy(a,0,buf,0,a.length);return a.length;}
            if(reads[0]>6)run.cancel();
            return -1;
        },q->q.length,run,()->time[0]);
        String result=session.open(new byte[2048],Dhcp.discover(),ack(60),client,0);
        assertTrue(result.contains("DHCP · адрес получен"));
        assertTrue(tunReads[0]>0);
        assertFalse(result.contains("Интернет подтверждён"));
    }

    @Test public void missingDnsIsNotReplaced(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        long[] time={0};
        Dhcp.Reply lease=ack(60);lease.dns=null;
        LanSession session=new LanSession((buf,t)->{time[0]+=t*1000000L;run.cancel();return -1;},
            q->q.length,run,()->time[0]);
        session.open(new byte[2048],Dhcp.discover(),lease,client,0);
        assertEquals("",run.dns);
        assertFalse(DhcpInternet.dnsReady(run.dns));
    }
}
