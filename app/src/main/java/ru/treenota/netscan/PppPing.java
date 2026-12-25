package ru.treenota.netscan;

import java.security.SecureRandom;
import static ru.treenota.netscan.Dhcp.*;

final class PppPing {
    private final byte[] frame=new byte[66];
    private long started,total;
    private int count,replies;
    private boolean waiting;
    PppPing(byte[] peer,int sid,Ipcp ip){this(peer,sid,ip,ip.remote,"узла PPP");}
    private final String title;
    PppPing(byte[] peer,int sid,Ipcp ip,byte[] dest,String title){
        this.title=title;
        System.arraycopy(peer,0,frame,0,12);
        put(frame,12,0x8864);frame[14]=0x11;put(frame,16,sid);
        put(frame,18,46);put(frame,20,0x0021);
        frame[22]=0x45;put(frame,24,44);frame[30]=1;frame[31]=1;
        System.arraycopy(ip.local,0,frame,34,4);
        System.arraycopy(dest,0,frame,38,4);
        put(frame,32,~sum(frame,22,20,0));
        frame[42]=8;
        byte[] nonce=new byte[16];new SecureRandom().nextBytes(nonce);
        System.arraycopy(nonce,0,frame,50,16);put(frame,46,word(nonce,0));
    }
    boolean tick(long now,LanMarker.Output out){
        if(waiting && now-started<1000000000L)return false;
        if(count==3)return true;
        put(frame,48,++count);put(frame,44,0);
        put(frame,44,~sum(frame,42,24,0));
        started=now;waiting=true;
        if(out.send(frame)!=frame.length)throw new IllegalStateException();
        return false;
    }
    // Caller has already verified the peer, PPPoE session and protocol.
    void receive(byte[] b,int n,long now){
        if(!waiting || now-started>1000000000L || n<66 || word(b,18)<46 || b[22]!=0x45
            || word(b,24)!=44 || (word(b,28)&0xbfff)!=0 || b[31]!=1 || word(b,42)!=0
            || sum(b,22,20,0)!=65535 || sum(b,42,24,0)!=65535)return;
        for(int i=0;i<4;i++)if(b[34+i]!=frame[38+i] || b[38+i]!=frame[34+i])return;
        for(int i=46;i<66;i++)if(b[i]!=frame[i])return;
        waiting=false;replies++;total+=now-started;
    }
    String report(){
        return "Ping "+title+" · "+replies+" из 3"+(replies==0?" · ICMP может быть ограничен":
            String.format(java.util.Locale.ROOT," · %.1f мс",total/(replies*1000000.0)));
    }
}
