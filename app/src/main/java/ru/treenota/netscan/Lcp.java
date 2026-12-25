package ru.treenota.netscan;

import java.util.Arrays;
import java.io.ByteArrayOutputStream;
import static ru.treenota.netscan.Dhcp.*;

// Bounded negotiation for a diagnostic session only (RFC 1661, RFC 2516).
final class Lcp {
    private final byte[] peer;
    private final int sid;
    private final LanMarker.Output output;
    private int id=1, mru=1492, attempts, replies;
    private boolean localAck,remoteAck;
    private String method;
    private long retryAt;
    String failure;

    Lcp(byte[] peer,int sid,LanMarker.Output output){
        this.peer=peer;this.sid=sid;this.output=output;
    }

    private boolean send(int code,int identifier,byte[] options){
        byte[] frame=new byte[Math.max(60,26+options.length)];
        System.arraycopy(peer,0,frame,0,12);
        put(frame,12,0x8864);
        frame[14]=0x11;
        put(frame,16,sid);
        put(frame,18,6+options.length);
        put(frame,20,0xc021);
        frame[22]=(byte)code;frame[23]=(byte)identifier;
        put(frame,24,4+options.length);
        System.arraycopy(options,0,frame,26,options.length);
        if(output.send(frame)==frame.length)return true;
        failure="Не удалось передать LCP по USB.";
        return false;
    }

    private byte[] options(){
        return new byte[]{1,4,(byte)(mru>>>8),(byte)mru};
    }
    void tick(long now){
        if(failure!=null || localAck || attempts>=3 || (attempts>0 && now-retryAt<0))return;
        attempts++;
        retryAt=now+1500000000L;
        send(1,id,options());
    }
    String method(){return method;}
    int mru(){return mru;}
    boolean done(){return localAck && remoteAck && failure==null;}
    String report(){
        String status=done()?"LCP согласован · MRU "+mru+" Б":
            failure!=null?failure:"LCP не завершён. Наш запрос "+(localAck?"подтверждён":"без подтверждения")
                +", запрос провайдера "+(remoteAck?"принят":"не согласован")+".";
        return method==null?status:status+"\nМетод авторизации · "+method;
    }

    void receive(byte[] b,int n,long now){
        if(failure!=null || !PppoeTrial.peer(b,n,peer) || word(b,16)!=sid || word(b,12)!=0x8864
                || b[15]!=0 || word(b,18)<6 || word(b,20)!=0xc021)return;
        int end=22+word(b,24);
        if(end<26 || end>20+word(b,18))return;
        int code=b[22]&255,ident=b[23]&255;
        if(code==5){
            if(send(6,ident,new byte[0]))failure="Концентратор запросил завершение PPP.";
            return;
        }
        if(code!=1){
            if(localAck || ident!=id || attempts==0 || end!=30 || b[26]!=1 || b[27]!=4)return;
            int value=word(b,28);
            if(code==2 && value==mru)localAck=true;
            else if(code==4 && value==mru)failure="Концентратор отклонил параметр MRU.";
            else if(code==3 && value>=128 && value<mru && attempts<3){
                mru=value;id++;retryAt=now;tick(now);
            }
            return;
        }
        String proposed=PppoeTrial.auth(b,n,peer,sid);
        if(proposed==null)return;
        ByteArrayOutputStream rejected=new ByteArrayOutputStream();
        boolean nak=false,seenMru=false,seenMagic=false;
        for(int i=26;i<end;){
            int type=b[i]&255,len=b[i+1]&255;
            // auth() already checked every option boundary and minimum length.
            if(type==1){
                if(len!=4 || seenMru)return;
                seenMru=true;
                int value=word(b,i+2);
                nak=value<128 || value>1492;
            }else if(type==5){
                if(len!=6 || seenMagic)return;
                seenMagic=true;
            }else if(type==3){
                if((word(b,i+2)==0xc023 || word(b,i+2)==0xc227) && len!=4)return;
                if(proposed.equals("неизвестный метод")){
                    failure="Неизвестный метод авторизации.";return;
                }
            }else rejected.write(b,i,len);
            i+=len;
        }
        if(++replies>12){failure="Слишком много повторов LCP.";return;}
        remoteAck=false;
        method=proposed;
        if(rejected.size()>0)send(4,ident,rejected.toByteArray());
        else if(nak)send(3,ident,new byte[]{1,4,5,(byte)212});
        else remoteAck=send(2,ident,Arrays.copyOfRange(b,26,end));
    }
}
