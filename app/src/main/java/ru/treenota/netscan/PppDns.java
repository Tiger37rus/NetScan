package ru.treenota.netscan;

import static ru.treenota.netscan.Dhcp.*;

/** One DNS query inside an existing PPPoE session. No Android resolver. */
final class PppDns {
    static final int FRAME=82,DNS=50,NAME=62;
    private final byte[] frame=new byte[FRAME];
    private final int id;
    private long started;
    private boolean waiting,done;
    private String result="DNS не проверялся.";
    PppDns(byte[] peer,int sid,Ipcp ip){
        System.arraycopy(peer,0,frame,0,12);
        put(frame,12,0x8864);frame[14]=0x11;put(frame,16,sid);
        put(frame,18,62);put(frame,20,0x0021);
        frame[22]=0x45;put(frame,24,60);frame[30]=64;frame[31]=17;
        System.arraycopy(ip.local,0,frame,34,4);
        byte[] dns=Ipcp.valid(ip.dns1)?ip.dns1:ip.dns2;
        System.arraycopy(dns,0,frame,38,4);
        put(frame,32,~sum(frame,22,20,0));
        put(frame,42,12000);put(frame,44,53);put(frame,46,40);put(frame,48,0);
        id=(frame[34]&255)*256+(frame[35]&255);
        put(frame,DNS,id==0?1:id);put(frame,DNS+2,0x0100);put(frame,DNS+4,1);
        byte[] name={7,'e','x','a','m','p','l','e',3,'c','o','m',0,0,1,0,1};
        System.arraycopy(name,0,frame,NAME,name.length);
        put(frame,48,~sum(frame,42,40,sum(frame,34,8,17+40)));
    }
    boolean tick(long now,LanMarker.Output out){
        if(done)return true;
        if(!waiting){
            started=now;waiting=true;
            if(out.send(frame)!=frame.length){result="DNS-запрос не передан в USB.";done=true;return true;}
        }
        if(now-started>=2000000000L){result="DNS-сервер не ответил через PPPoE.";done=true;return true;}
        return false;
    }
    void receive(byte[] b,int n){
        if(!waiting || done || n<NAME+17 || b[22]!=0x45 || word(b,20)!=0x0021 || b[31]!=17)return;
        for(int i=0;i<4;i++)if(b[34+i]!=frame[38+i] || b[38+i]!=frame[34+i])return;
        if(word(b,42)!=53 || word(b,44)!=12000)return;
        if(word(b,DNS)!=word(frame,DNS) || (b[DNS+2]&128)==0)return;
        int code=b[DNS+3]&15,answers=word(b,DNS+6);
        done=true;
        result=code==0 && answers>0?"DNS через PPPoE ответил.":"DNS через PPPoE ответил отказом ("+code+").";
    }
    String report(){return result;}
    byte[] query(){return frame;}
}
