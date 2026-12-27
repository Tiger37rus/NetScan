package ru.treenota.netscan;

import java.util.Arrays;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.sum;
import static ru.treenota.netscan.Dhcp.word;

/** Shared Ethernet IPv4 path. USB drivers only carry the finished frames. */
final class LanPath {
    final byte[] mac,local,mask,gateway,dns1,dns2;
    final int prefix,mtu;
    private final byte[][] ips=new byte[8][4];
    private final byte[][] macs=new byte[8][6];
    private final long[] seen=new long[8];
    private int cached;
    int tunIn,frames,usbOk,usbFail,ethIn,arpIn,ipv4In,tunOut,dropped;
    int usbRxBytes,usbTxBytes,dnsTx,dnsRx,dropLink,queuePeak;
    long handleNs,handleMaxNs;
    String dropWhy="";
    void clearArp(){cached=0;}
    void handled(long ns){if(ns>0){handleNs+=ns;if(ns>handleMaxNs)handleMaxNs=ns;}}
    void queue(int depth){if(depth>queuePeak)queuePeak=depth;}
    LanPath(byte[] mac,byte[] local,byte[] mask,byte[] gateway,byte[] dns1,byte[] dns2,int mtu){
        this.mac=mac.clone();this.local=local.clone();this.mask=mask.clone();
        this.gateway=gateway==null?new byte[4]:gateway.clone();
        this.dns1=dns1==null?new byte[4]:dns1.clone();
        this.dns2=dns2==null?new byte[4]:dns2.clone();
        this.prefix=prefix(mask);this.mtu=mtu>=576 && mtu<=1500?mtu:1500;
    }
    static int prefix(byte[] mask){
        if(mask==null || mask.length!=4)return 0;
        int bits=0;
        boolean zero=false;
        for(byte part:mask)for(int i=7;i>=0;i--){
            boolean one=((part>>i)&1)==1;
            if(zero && one)return 0;
            if(one)bits++;else zero=true;
        }
        return bits;
    }
    static byte[] parse(String ip){
        byte[] out=new byte[4];
        if(ip==null)return out;
        String[] p=ip.trim().split("\\.");
        if(p.length!=4)return out;
        try{for(int i=0;i<4;i++)out[i]=(byte)Integer.parseInt(p[i]);}catch(NumberFormatException e){return new byte[4];}
        return out;
    }
    boolean onLink(byte[] ip){
        if(ip==null || prefix==0)return false;
        for(int i=0;i<4;i++){
            int bits=Math.min(8,Math.max(0,prefix-i*8));
            int keep=bits==0?0:(0xff<<(8-bits))&255;
            if((ip[i]&keep)!=(local[i]&keep))return false;
        }
        return true;
    }
    byte[] nextHop(byte[] dest){
        if(onLink(dest))return dest;
        if(gateway==null || (gateway[0]|gateway[1]|gateway[2]|gateway[3])==0)return null;
        return gateway;
    }
    void learn(byte[] ip,byte[] who,long now){
        if(ip==null || who==null || who.length!=6)return;
        for(int i=0;i<cached;i++)if(Arrays.equals(ips[i],ip)){System.arraycopy(who,0,macs[i],0,6);seen[i]=now;return;}
        if(cached==ips.length)cached=0;
        ips[cached]=ip.clone();macs[cached]=who.clone();seen[cached]=now;cached++;
    }
    byte[] cached(byte[] ip,long now){
        for(int i=0;i<cached;i++)if(Arrays.equals(ips[i],ip) && now-seen[i]<60_000_000_000L)return macs[i];
        return null;
    }
    byte[] arp(byte[] target,boolean reply,byte[] who){
        byte[] b=new byte[60];
        if(reply && who!=null)System.arraycopy(who,0,b,0,6);else Arrays.fill(b,0,6,(byte)-1);
        System.arraycopy(mac,0,b,6,6);
        put(b,12,0x0806);put(b,14,1);put(b,16,0x0800);b[18]=6;b[19]=4;put(b,20,reply?2:1);
        System.arraycopy(mac,0,b,22,6);System.arraycopy(local,0,b,28,4);
        if(reply && who!=null)System.arraycopy(who,0,b,32,6);
        System.arraycopy(target,0,b,38,4);
        return b;
    }
    byte[] echo(byte[] dest,int id,int seq){
        byte[] ip=new byte[28];
        ip[0]=0x45;put(ip,2,28);ip[8]=64;ip[9]=1;
        System.arraycopy(local,0,ip,12,4);System.arraycopy(dest,0,ip,16,4);
        put(ip,10,0);put(ip,10,~sum(ip,0,20,0));
        ip[20]=8;put(ip,24,id);put(ip,26,seq);
        put(ip,22,0);put(ip,22,~sum(ip,20,8,0));
        return ip;
    }
    byte[] dns(byte[] dest,int id){
        byte[] q={7,'e','x','a','m','p','l','e',3,'c','o','m',0,0,1,0,1};
        byte[] ip=new byte[20+8+12+q.length];
        ip[0]=0x45;put(ip,2,ip.length);ip[8]=64;ip[9]=17;
        System.arraycopy(local,0,ip,12,4);System.arraycopy(dest,0,ip,16,4);
        put(ip,10,0);put(ip,10,~sum(ip,0,20,0));
        put(ip,20,12000);put(ip,22,53);put(ip,24,8+12+q.length);
        put(ip,28,id);ip[30]=1;ip[32]=1;
        System.arraycopy(q,0,ip,40,q.length);
        int udp=sum(ip,20,ip.length-20,sum(ip,12,8,17+(ip.length-20)));
        put(ip,26,~udp);
        return ip;
    }
    boolean echoReply(byte[] ip,int n,int id){
        return echoReply(ip,n,id,-1,null);
    }
    boolean echoReply(byte[] ip,int n,int id,int seq,byte[] from){
        if(ip==null || n<28 || (ip[0]&0xf0)!=0x40 || ip[9]!=1 || ip[20]!=0)return false;
        int total=word(ip,2);
        int ihl=(ip[0]&15)*4;
        if(total<28 || total>n || ihl<20 || ihl+8>total)return false;
        if(sum(ip,ihl,total-ihl,0)!=0xffff)return false;
        if(word(ip,24)!=id)return false;
        if(seq>=0 && word(ip,26)!=seq)return false;
        if(!Arrays.equals(Arrays.copyOfRange(ip,16,20),local))return false;
        return from==null || Arrays.equals(Arrays.copyOfRange(ip,12,16),from);
    }
    boolean dnsReply(byte[] ip,int n,int id){
        return dnsReply(ip,n,id,null);
    }
    boolean dnsReply(byte[] ip,int n,int id,byte[] from){
        if(ip==null || n<40 || (ip[0]&0xf0)!=0x40 || ip[9]!=17)return false;
        if(word(ip,20)!=53 || word(ip,22)!=12000 || word(ip,28)!=id)return false;
        if(!Arrays.equals(Arrays.copyOfRange(ip,16,20),local))return false;
        return from==null || Arrays.equals(Arrays.copyOfRange(ip,12,16),from);
    }
    byte[] wrap(byte[] ip,int n,long now){
        if(ip==null || n<20 || (ip[0]&0xf0)!=0x40){drop("не IPv4");return null;}
        if(PppWrap.ipv6(ip,n)){drop("IPv6 не обходит туннель");return null;}
        int total=word(ip,2);
        if(total<20 || total>n || total>mtu){drop("длина IPv4");return null;}
        byte[] dest=Arrays.copyOfRange(ip,16,20);
        byte[] hop=nextHop(dest);
        if(hop==null){drop("нет шлюза");return null;}
        byte[] who=cached(hop,now);
        if(who==null){drop("нет MAC");return null;}
        byte[] frame=new byte[Math.max(60,14+total)];
        System.arraycopy(who,0,frame,0,6);System.arraycopy(mac,0,frame,6,6);
        put(frame,12,0x0800);System.arraycopy(ip,0,frame,14,total);
        frames++;
        usbTxBytes+=frame.length;
        if(ip[9]==17 && n>=24 && word(ip,22)==53)dnsTx++;
        return frame;
    }
    byte[] unwrap(byte[] frame,int n,long now){
        if(frame==null || n<34){drop("короткий кадр");return null;}
        ethIn++;
        int type=word(frame,12);
        usbRxBytes+=n;
        if(type==0x0806){arpIn++;takeArp(frame,n,now);return null;}
        if(type!=0x0800){drop("не IPv4 Ethernet");return null;}
        if((frame[14]&0xf0)!=0x40){drop("не IPv4");return null;}
        int total=word(frame,16);
        if(total<20 || 14+total>n){drop("обрезанный IPv4");return null;}
        byte[] dest=Arrays.copyOfRange(frame,30,34);
        if(broadcast(dest)){drop("широковещательный IPv4");return null;}
        if(!Arrays.equals(dest,local)){drop("чужой IPv4");return null;}
        learn(Arrays.copyOfRange(frame,26,30),Arrays.copyOfRange(frame,6,12),now);
        ipv4In++;
        if(frame[23]==17 && total>=28 && word(frame,34)==53)dnsRx++;
        return Arrays.copyOfRange(frame,14,14+total);
    }
    private void takeArp(byte[] frame,int n,long now){
        if(n<42 || word(frame,14)!=1 || word(frame,16)!=0x0800)return;
        int op=word(frame,20);
        byte[] sender=Arrays.copyOfRange(frame,28,32);
        byte[] who=Arrays.copyOfRange(frame,22,28);
        if(op==2 || op==1)learn(sender,who,now);
    }
    boolean asksUs(byte[] frame,int n){
        return n>=42 && word(frame,12)==0x0806 && word(frame,20)==1
            && Arrays.equals(Arrays.copyOfRange(frame,38,42),local);
    }
    private boolean broadcast(byte[] ip){
        if(ip==null)return false;
        if((ip[0]&255)==255 && (ip[1]&255)==255 && (ip[2]&255)==255 && (ip[3]&255)==255)return true;
        if(prefix<=0)return false;
        for(int i=0;i<4;i++){
            int bits=Math.min(8,Math.max(0,prefix-i*8));
            int keep=bits==0?0:(0xff<<(8-bits))&255;
            if(((ip[i]|keep)&255)!=255)return false;
        }
        return true;
    }
    void sent(boolean ok){if(ok)usbOk++;else {usbFail++;if(usbFail==1)dropWhy="первая ошибка USB";}}
    void delivered(){tunOut++;}
    void drop(String why){dropped++;if(dropWhy.isEmpty())dropWhy=why;}
    String stats(){
        return "TUN "+tunIn+" · кадров "+frames+" · USB OK "+usbOk+" · USB ошибок "+usbFail
            +" · Ethernet "+ethIn+" · ARP "+arpIn+" · IPv4 "+ipv4In+" · в TUN "+tunOut
            +" · отброшено "+dropped+(dropWhy.isEmpty()?"":" · "+dropWhy)
            +" · USB RX "+usbRxBytes+" Б · USB TX "+usbTxBytes+" Б"
            +" · DNS TX "+dnsTx+" · DNS RX "+dnsRx
            +" · очередь "+queuePeak
            +" · задержка макс "+(handleMaxNs/1000000L)+" мс"
            +(dropLink==0?"":" · без линка "+dropLink);
    }
}
