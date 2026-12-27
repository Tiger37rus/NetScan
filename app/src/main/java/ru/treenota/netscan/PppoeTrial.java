package ru.treenota.netscan;

import java.util.Arrays;
import java.util.function.LongSupplier;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;

// Short, explicitly requested PPPoE trial. Never receives credentials.
final class PppoeTrial {
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final LongSupplier clock;
    PppoeTrial(EcmTrial.Input input,LanMarker.Output output,CableRun run,LongSupplier clock){
        this.input=input;this.output=output;this.run=run;this.clock=clock;
    }
    static byte[] select(byte[] q,byte[] offer,int n){
        if(PppoeDiscovery.offer(offer,n,q)==null)return null;
        byte[] r=Arrays.copyOf(q,1514);
        System.arraycopy(offer,6,r,0,6);
        r[15]=0x19;
        int pos=20+word(q,18);
        boolean cookie=false,relay=false;
        for(int i=20;i<20+word(offer,18);){
            int tag=word(offer,i),len=4+word(offer,i+2);
            if(tag==0)break;
            if(tag==0x104 || tag==0x110){
                if(pos+len>r.length || (tag==0x104?cookie:relay))return null;
                if(tag==0x104)cookie=true;else relay=true;
                System.arraycopy(offer,i,r,pos,len);pos+=len;
            }
            i+=len;
        }
        put(r,18,pos-20);
        return Arrays.copyOf(r,Math.max(60,pos));
    }
    static boolean peer(byte[] b,int n,byte[] r){
        if(n<20 || n>b.length || b[14]!=0x11 || word(b,18)>Math.min(n-20,1494))return false;
        for(int i=0;i<6;i++)if(b[i]!=r[i+6] || b[i+6]!=r[i])return false;
        return true;
    }
    // Zero ignores unrelated frames. Negative identifies a correlated rejection.
    static int confirmation(byte[] b,int n,byte[] r){
        if(!peer(b,n,r) || word(b,12)!=0x8863 || (b[15]&255)!=0x65)return 0;
        int sid=word(b,16),end=20+word(b,18),size=word(r,22);
        boolean token=false,service=false,error=false;
        for(int i=20;i<end;){
            if(end-i<4)return 0;
            int type=word(b,i),len=word(b,i+2);
            i+=4;
            if(len>end-i)return 0;
            if(type==0){if(len!=0)return 0;break;}
            if(type==0x103){
                if(token || len!=8)return 0;
                for(int j=0;j<8;j++)if(b[i+j]!=r[28+size+j])return 0;
                token=true;
            }else if(type==0x101){
                if(service || (size!=0 && len!=size))return 0;
                for(int j=0;j<size;j++)if(b[i+j]!=r[24+j])return 0;
                service=true;
            }else if(type>=0x201 && type<=0x203)error=true;
            i+=len;
        }
        if(!token || sid==65535)return 0;
        if(sid==0)return error?-1:0;
        return service && !error?sid:0;
    }
    static String auth(byte[] b,int n,byte[] r,int sid){
        if(!peer(b,n,r) || word(b,16)!=sid || word(b,12)!=0x8864 || b[15]!=0
                || word(b,18)<6 || word(b,20)!=0xc021 || b[22]!=1)return null;
        int end=22+word(b,24);
        if(end<26 || end>20+word(b,18))return null;
        String method=null;
        for(int i=26;i<end;){
            if(i+2>end)return null;
            int len=b[i+1]&255;
            if(len<2 || i+len>end)return null;
            if(b[i]==3){
                if(len<4 || method!=null)return null;
                int proto=word(b,i+2);
                if(proto==0xc223 && len!=5)return null;
                method=proto==0xc023?"PAP":proto==0xc223?((b[i+4]&255)==5?"CHAP-MD5":"CHAP"):
                    proto==0xc227?"EAP":"неизвестный метод";
            }
            i+=len;
        }
        return method==null?"в запросе LCP не указан":method;
    }
    String test(byte[] b,int n,byte[] q){
        byte[] r=select(q,b,n);
        if(r==null)return "Не удалось подготовить запрос сеанса.";
        run.stage("Открываем тестовый сеанс PPPoE");
        if(run.cancelled())return "Проверка остановлена.";
        if(output.send(r)!=r.length)return "Ошибка отправки PADR.";
        long end=clock.getAsLong()+3000000000L;
        int sid=0;
        Lcp lcp=null;
        String info="Метод авторизации не получен.";
        boolean sent=false,remote=false;
        try{
            // After PADR allow a short window for PADS even if cancelled, to send PADT.
            for(int i=0;i<8192;i++){
                if(sid>0 && run.cancelled()){info="Проверка остановлена.";break;}
                long left=end-clock.getAsLong();
                if(left<=0)break;
                if(lcp!=null){
                    lcp.tick(clock.getAsLong());
                    if(lcp.failure!=null){info=lcp.report();break;}
                }
                int got=input.read(b,(int)Math.min(200,(left+999999)/1000000));
                if(sid==0){
                    sid=confirmation(b,got,r);
                    if(sid<0)return "Концентратор отклонил запрос сеанса.";
                    if(sid==0)continue;
                    if(run.marks!=null)run.marks.mark("PADS");
                    end=clock.getAsLong()+5000000000L;
                    lcp=new Lcp(r,sid,output);
                    info=lcp.report();
                    run.stage("Сеанс открыт · согласуем параметры PPP");
                }else if(peer(b,got,r) && word(b,12)==0x8863 && (b[15]&255)==0xa7 && word(b,16)==sid){
                    remote=true;break;
                }else{
                    if(run.cancelled()){info="Проверка остановлена.";break;}
                    lcp.receive(b,got,clock.getAsLong());
                    info=lcp.report();
                    if(lcp.done() && (run.mode==CableRun.Mode.ONLINE || run.mode==CableRun.Mode.AUTH)){
                        PppSession session=new PppSession(run,input,output,clock,r,sid);
                        session.concentrator=run.chosenName==null||run.chosenName.isEmpty()?
                            (run.target==null?"":run.target.ac):run.chosenName;
                        session.mru=lcp.mru();
                        info+="\n"+session.connect(b,lcp.method());
                        remote=session.remote;
                        if(remote)return info;
                        break;
                    }
                    if(lcp.done() || lcp.failure!=null)break;
                }
            }
        }catch(RuntimeException e){info="Обмен по USB прерван.";}
        finally{
            if(sid>0 && !remote && !LinkHub.stopRequested){
                byte[] close=new byte[60];
                System.arraycopy(r,0,close,0,15);
                close[15]=(byte)0xa7;put(close,16,sid);
                try{sent=output.send(close)==close.length;}catch(RuntimeException ignored){}
            }
        }
        if(sid==0)return "Открытие сеанса не подтверждено. Ответ PADS не получен.";
        if(remote)return "Концентратор открыл и завершил сеанс.";
        return "Сеанс PPPoE открыт (PADS)\n"+info+"\n"+(sent?"Запрос завершения PADT передан в USB.":"Завершение не подтверждено. Ошибка отправки PADT.");
    }
}
