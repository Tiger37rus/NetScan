package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import static ru.treenota.netscan.Dhcp.*;

// RFC 2516 sections 5.1–5.2. No session or credentials.
final class PppoeDiscovery implements EcmTrial.Input {
    static final class Seen {
        final String name,rawName,service,mac;
        int count;
        final long firstMs;
        Seen(String name,String rawName,String service,String mac,long firstMs){
            this.name=name;this.rawName=rawName;this.service=service;this.mac=mac;this.firstMs=firstMs;this.count=1;
        }
    }

    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final byte[] mac;
    private final LongSupplier clock;
    private String result;
    private final List<Seen> found=new ArrayList<>();
    private final Map<String,byte[]> frames=new LinkedHashMap<>();

    PppoeDiscovery(EcmTrial.Input input,LanMarker.Output output,CableRun run,byte[] mac,LongSupplier clock){
        this.input=input; this.output=output; this.run=run; this.mac=mac; this.clock=clock;
    }

    static byte[] request(byte[] mac){
        return request(mac,"");
    }

    static byte[] request(byte[] mac,String service){
        byte[] value=service.getBytes(StandardCharsets.UTF_8);
        if(value.length>255)throw new IllegalArgumentException();
        int tag=24+value.length;
        byte[] frame=new byte[Math.max(60,tag+12)];
        Arrays.fill(frame,0,6,(byte)255);
        System.arraycopy(mac,0,frame,6,6);
        put(frame,12,0x8863);
        frame[14]=0x11;frame[15]=9;
        put(frame,18,16+value.length);
        put(frame,20,0x101);
        put(frame,22,value.length);
        System.arraycopy(value,0,frame,24,value.length);
        put(frame,tag,0x103);
        put(frame,tag+2,8);
        byte[] token=new byte[8];
        new SecureRandom().nextBytes(token);
        System.arraycopy(token,0,frame,tag+4,8);
        return frame;
    }

    private static String label(byte[] b,int at,int len){
        return new String(b,at,Math.min(len,96),StandardCharsets.UTF_8)
            .replaceAll("[^\\p{L}\\p{N} ._:/@-]","?").trim();
    }

    static String macText(byte[] mac){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<6;i++){
            if(i>0)s.append(':');
            s.append(String.format("%02x",mac[i]&255));
        }
        return s.toString();
    }

    static Seen parse(byte[] b,int n,byte[] q,long firstMs){
        if(n<20 || n>b.length || word(b,12)!=0x8863 || word(b,14)!=0x1107 || word(b,16)!=0)return null;
        for(int i=0;i<6;i++)if(b[i]!=q[i+6])return null;
        byte[] src=Arrays.copyOfRange(b,6,12);
        if(!EcmAddress.unicast(src) || Arrays.equals(src,Arrays.copyOfRange(q,6,12)))return null;
        int end=20+word(b,18);
        if(end>n || end>1514)return null;
        String name=null,service="",rawName="";
        int size=word(q,22);
        boolean token=false,matched=false;
        for(int i=20;i<end;){
            if(end-i<4)return null;
            int type=word(b,i),len=word(b,i+2);
            i+=4;
            if(len>end-i)return null;
            if(type==0){if(len!=0)return null;break;}
            if(type==0x103){
                if(token || len!=8)return null;
                for(int j=0;j<8;j++)if(b[i+j]!=q[28+size+j])return null;
                token=true;
            }else if(type==0x102){
                if(name!=null)return null;
                name=label(b,i,len);
                rawName=new String(b,i,len,StandardCharsets.UTF_8).trim();
            }else if(type==0x101){
                boolean same=len==size;
                for(int j=0;same && j<len;j++)same=b[i+j]==q[24+j];
                if(same)matched=true;
                if(len>0 && (same || service.isEmpty()))service=label(b,i,len);
            }else if(type>=0x201 && type<=0x203)return null;
            i+=len;
        }
        if(!token || !matched || name==null)return null;
        return new Seen(name,rawName,service,macText(src),firstMs);
    }

    static String offer(byte[] b,int n,byte[] q){
        Seen seen=parse(b,n,q,0);
        if(seen==null)return null;
        return "Получен ответ PPPoE (PADO)\nКонцентратор · "+(seen.name.isEmpty()?"имя не указано":seen.name)
            +(seen.rawName.isEmpty()?"":"\n"+OperatorBook.current.ac(seen.rawName))
            +(seen.service.isEmpty()?"":"\nСервис · "+seen.service);
    }

    List<Seen> concentrators(){return found;}

    private boolean collect(){
        return run.mode==CableRun.Mode.PPPOE || run.mode==CableRun.Mode.OPERATOR;
    }

    private void remember(Seen seen,byte[] frame,int n){
        for(Seen old:found){
            if(old.mac.equals(seen.mac)){old.count++;return;}
        }
        found.add(seen);
        frames.put(seen.mac,Arrays.copyOf(frame,n));
    }
    private boolean selective(){
        return run.target!=null && run.target.mode!=PppTarget.Mode.AUTO
            && (run.mode==CableRun.Mode.ONLINE || run.mode==CableRun.Mode.SESSION || run.mode==CableRun.Mode.AUTH);
    }
    private String openChosen(byte[] buffer,byte[] q){
        run.discovered=new ArrayList<>(found);
        PppTarget.Decision decision=PppTarget.choose(found,run.target);
        if(decision.blocked || decision.chosen==null){
            return decision.notice+"\nСеанс не открывался.";
        }
        byte[] frame=frames.get(decision.chosen.mac);
        if(frame==null)return "Не удалось сохранить ответ выбранного концентратора.";
        System.arraycopy(frame,0,buffer,0,Math.min(frame.length,buffer.length));
        run.chosenName=decision.chosen.name.isEmpty()?decision.chosen.rawName:decision.chosen.name;
        if(run.target!=null)run.target=new PppTarget(run.target.mode,run.chosenName,decision.chosen.mac);
        String notice=decision.notice.isEmpty()?"":decision.notice+"\n";
        return notice+offer(buffer,frame.length,q)+"\nВремя ожидания · "+decision.chosen.firstMs+" мс\n"
            +(opensSession()?
                new PppoeTrial(input,output,run,clock).test(buffer,frame.length,q):"Сеанс не открывался.");
    }

    private String describe(){
        if(found.isEmpty())
            return "За время проверки подходящий ответ PPPoE не получен. Проверьте подключение напрямую к линии провайдера.";
        StringBuilder s=new StringBuilder("PPPoE · обнаружено концентраторов ").append(found.size());
        int packets=0;
        for(Seen seen:found){
            packets+=seen.count;
            String title=seen.name.isEmpty()?"имя не указано":seen.name;
            s.append("\nPPPoE-концентратор · ").append(title)
                .append(" · MAC ").append(seen.mac)
                .append(" · ").append(seen.firstMs).append(" мс")
                .append(" · ответов ").append(seen.count);
            if(!seen.rawName.isEmpty()){
                String hint=OperatorBook.current.ac(seen.rawName);
                s.append('\n').append(hint.startsWith("Нет совпадения")?"Концентратор отсутствует в справочнике.":hint);
            }
            if(!seen.service.isEmpty())s.append("\nСервис · ").append(seen.service);
        }
        s.append("\nКадров PADO · ").append(packets);
        s.append("\nСеанс не открывался.");
        return s.toString();
    }

    public int read(byte[] b,int timeout){
        if(!EcmAddress.unicast(mac)){result="Для проверки PPPoE нужен MAC адаптера.";return 0;}
        byte[] q=request(mac,run.service);
        long start=clock.getAsLong();
        int errors=0,last=0;
        boolean collecting=collect() || selective();
        for(int attempt=0;attempt<2 && !run.cancelled();attempt++){
            run.stage(collecting?"Собираем ответы PPPoE · "+(attempt+1)+" из 2":"Ждём ответ PPPoE · "+(attempt+1)+" из 2");
            if(run.cancelled())break;
            if(output.send(q)!=q.length){result="Не удалось передать запрос PPPoE по USB.";return -1;}
            long limit=start+(attempt==0?timeout/2:timeout)*1000000L;
            for(int count=0;count<8192 && !run.cancelled();count++){
                long now=clock.getAsLong();
                if(now>=limit)break;
                int wait=(int)Math.min(250,(limit-now+999999)/1000000);
                int n=input.read(b,wait);
                if(run.cancelled())break;
                if(n<=0 && clock.getAsLong()-now<wait*500000L){
                    if(++errors>=4){result="Ошибка чтения USB при проверке PPPoE.";return -1;}
                }else errors=0;
                Seen seen=parse(b,n,q,(clock.getAsLong()-start)/1000000);
                if(seen==null)continue;
                last=n;
                remember(seen,b,n);
                if(run.marks!=null)run.marks.mark("PADO");
                if(!collecting){
                    run.chosenName=seen.name.isEmpty()?seen.rawName:seen.name;
                    run.discovered=new ArrayList<>(found);
                    result=offer(b,n,q)+"\nВремя ожидания · "+seen.firstMs+" мс\n";
                    result+=opensSession()?
                        new PppoeTrial(input,output,run,clock).test(b,n,q):"Сеанс не открывался.";
                    return n;
                }
            }
        }
        run.discovered=new ArrayList<>(found);
        if(selective() && !run.cancelled()){
            result=openChosen(b,q);
            return last;
        }
        if(run.cancelled()){
            result=found.isEmpty()?"Проверка остановлена.":describe()+"\nПроверка остановлена.";
            return last;
        }
        result=collecting?describe():
            "За время проверки подходящий ответ PPPoE не получен. Проверьте подключение напрямую к линии провайдера.";
        return last;
    }
    public String summary(){return result;}
    private boolean opensSession(){
        return run.mode==CableRun.Mode.SESSION || run.mode==CableRun.Mode.ONLINE || run.mode==CableRun.Mode.AUTH;
    }
}
