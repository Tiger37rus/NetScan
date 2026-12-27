package ru.treenota.netscan;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongSupplier;
import static ru.treenota.netscan.CableRun.Mode;

final class Dhcp implements EcmTrial.Input {
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private String result;
    private final CableRun run;
    private final byte[] adapter;
    private final LongSupplier clock;
    private final List<Seen> offers=new ArrayList<>();
    private long firstUsbAt;
    private boolean lanEarly;
    private long lanWatchNs;
    private long startedNs;
    Dhcp(EcmTrial.Input input,LanMarker.Output output){
        this(input,output,false);
    }
    Dhcp(EcmTrial.Input input,LanMarker.Output output,boolean lease){
        this(input,output,new CableRun(lease ? Mode.LEASE : Mode.OFFER, stage -> {}),null,System::nanoTime);
    }

    Dhcp(EcmTrial.Input input, LanMarker.Output output, CableRun run, byte[] adapter, LongSupplier clock){
        this.run=run;
        this.adapter=adapter;
        this.clock=clock;
        this.input=input;
        this.output=output;
    }

    static int word(byte[] b,int i){return (b[i]&255)*256+(b[i+1]&255);}
    static void put(byte[] b,int i,int value){
        b[i]=(byte)(value>>>8);
        b[i+1]=(byte)value;
    }
    static int sum(byte[] b,int i,int len,int seed){
        for(;len>=2;len-=2,i+=2)seed+=word(b,i);
        if(len==1)seed+=(b[i]&255)<<8;
        while(seed>65535)seed=(seed&65535)+(seed>>>16);
        return seed;
    }

    // Ethernet II, IPv4, UDP, 300-byte BOOTP/DHCP payload.
    static byte[] discover(){
        byte[] b=new byte[342];
        SecureRandom random=new SecureRandom();
        byte[] id=new byte[10];
        random.nextBytes(id);
        id[0]=(byte)((id[0]&252)|2);
        Arrays.fill(b,0,6,(byte)-1);
        System.arraycopy(id,0,b,6,6);
        put(b,12,0x0800);
        b[14]=0x45;
        put(b,16,b.length-14);
        b[22]=64;
        b[23]=17;
        Arrays.fill(b,30,34,(byte)-1);
        put(b,24,~sum(b,14,20,0));
        put(b,34,68);
        put(b,36,67);
        put(b,38,b.length-34);
        b[42]=1; b[43]=1; b[44]=6;
        System.arraycopy(id,6,b,46,4);
        put(b,52,0x8000);
        System.arraycopy(id,0,b,70,6);
        byte[] options={99,-126,83,99,53,1,1,55,3,1,3,6,-1};
        System.arraycopy(options,0,b,278,options.length);
        return b;
    }

    static String ip(byte[] b,int i){
        return (b[i]&255)+"."+(b[i+1]&255)+"."+(b[i+2]&255)+"."+(b[i+3]&255);
    }

    static String offer(byte[] b,int n,byte[] request){
        Reply r=parse(b,n,request);
        return r!=null && r.type==2?r.text:null;
    }

    static final class Seen {
        final String ip,mask,cidr,server,gateway,dns,mac,relay,lease,extra;
        final byte[] address,maskBytes,serverBytes;
        int count;
        final long firstMs,replyMs;
        final int discover;
        Seen(Reply r,long firstMs){
            this(r,firstMs,firstMs,1);
        }
        Seen(Reply r,long firstMs,long replyMs,int discover){
            this.ip=ip(r.address,0);
            this.mask=r.mask==null?"не предоставлен сервером":ip(r.mask,0);
            this.cidr=cidr(r.mask);
            this.server=r.server==null?"не предоставлен сервером":ip(r.server,0);
            this.gateway=r.routers==null||r.routers.isEmpty()?"не предоставлен сервером":r.routers;
            this.dns=r.dns==null||r.dns.equals("—")?"не предоставлен сервером":r.dns;
            this.mac=macText(r.mac);
            this.relay=r.relay;
            this.lease=r.duration==0?"не предоставлен сервером":r.duration+" с";
            this.extra=r.extra==null?"":r.extra;
            this.address=r.address;
            this.maskBytes=r.mask;
            this.serverBytes=r.server;
            this.firstMs=firstMs;
            this.replyMs=replyMs;
            this.discover=discover;
            this.count=1;
        }
        String key(){return server+"|"+ip+"|"+mac;}
    }

    static String macText(byte[] mac){
        if(mac==null || mac.length!=6)return "—";
        StringBuilder s=new StringBuilder();
        for(int i=0;i<6;i++){
            if(i>0)s.append(':');
            s.append(String.format("%02x",mac[i]&255));
        }
        return s.toString();
    }

    List<Seen> collected(){return offers;}
    boolean lanEarly(){return lanEarly;}

    private boolean collect(){
        return run.mode==Mode.OPERATOR;
    }
    static String cidr(byte[] mask){
        if(mask==null || mask.length!=4)return "не предоставлен сервером";
        int bits=0;
        boolean zero=false;
        for(byte value:mask){
            for(int i=7;i>=0;i--){
                boolean one=((value>>i)&1)!=0;
                if(one){
                    if(zero)return "не предоставлен сервером";
                    bits++;
                }else zero=true;
            }
        }
        return "/"+bits;
    }

    private void remember(Reply r,long firstMs,long replyMs,int discover){
        Seen seen=new Seen(r,firstMs,replyMs,discover);
        for(Seen old:offers){
            if(old.key().equals(seen.key())){old.count++;return;}
        }
        offers.add(seen);
    }

    private String describeOffers(long elapsed){
        if(offers.isEmpty())return "Подходящего предложения DHCP не получено.";
        StringBuilder s=new StringBuilder("DHCP · обнаружено предложений ").append(offers.size());
        int packets=0;
        for(Seen seen:offers){
            packets+=seen.count;
            s.append("\nDHCP-предложение · ").append(seen.ip)
                .append(" · маска ").append(seen.mask)
                .append(" · сервер ").append(seen.server)
                .append(" · шлюз ").append(seen.gateway)
                .append(" · DNS ").append(seen.dns)
                .append(" · MAC ").append(seen.mac)
                .append(" · от начала ").append(seen.firstMs).append(" мс")
                .append(" · от запроса ").append(seen.replyMs).append(" мс")
                .append(" · DISCOVER ").append(seen.discover)
                .append(" · ответов ").append(seen.count);
            if(seen.relay!=null && !"0.0.0.0".equals(seen.relay))
                s.append("\nРетранслятор ").append(seen.relay);
        }
        s.append("\nКадров DHCPOFFER · ").append(packets);
        s.append("\nАренда не запрошена.");
        if(elapsed>=0)s.append("\nОкно проверки · ").append(elapsed).append(" мс");
        return s.toString();
    }

    static class Reply {
        int type;
        long duration,t1,t2;
        byte[] address,server,mac,mask,router;
        boolean direct;
        String text,relay,dns="—",routers="",domain,ntp,routes,mtu;
        String extra="";
        String operatorSummary(){
            String hint=EthernetState.hint(address,OperatorBook.prefix(mask));
            return hint+"\n"+text+("0.0.0.0".equals(relay)?"":"\nРетранслятор "+relay);
        }
    }
    static Reply parse(byte[] b,int n,byte[] request){
        Reply r=new Reply();
        if(n<286 || n>b.length || word(b,12)!=0x0800 || (b[14]&240)!=64)return null;
        int h=(b[14]&15)*4, u=14+h, p=u+8, end=14+word(b,16);
        if(h<20 || end>n || end<p+244 || b[23]!=17 || (word(b,20)&0xbfff)!=0 ||
           sum(b,14,h,0)!=65535 || word(b,u)!=67 || word(b,u+2)!=68 ||
           word(b,u+4)!=end-u)return null;
        if(word(b,u+6)!=0 && sum(b,u,end-u,sum(b,26,8,17+end-u))!=65535)return null;
        if(b[p]!=2 || b[p+1]!=1 || b[p+2]!=6)return null;
        for(int i=0;i<4;i++)
            if(b[p+4+i]!=request[46+i] || b[p+236+i]!=request[278+i])return null;
        for(int i=0;i<6;i++)if(b[p+28+i]!=request[6+i])return null;
        boolean type=false;
        String server=null,mask="—",gateway="—",dns="—";
        StringBuilder dnsAll=new StringBuilder(),routerAll=new StringBuilder(),ntpAll=new StringBuilder();
        for(int i=p+240;i<end;){
            int tag=b[i++]&255;
            if(tag==0)continue;
            if(tag==255){
                if(!type || server==null)return null;
                if(r.type!=6 && ((b[p+16]&255)>=224 || b[p+16]==0 || b[p+16]==127))return null;
                r.address=Arrays.copyOfRange(b,p+16,p+20);
                r.mac=Arrays.copyOfRange(b,6,12);
                r.relay=ip(b,p+24);
                r.direct=server.equals(ip(b,26)) && ip(b,p+24).equals("0.0.0.0")
                    && (b[6]&1)==0 && !Arrays.equals(r.mac,new byte[6]);
                r.dns=dns;
                r.routers=routerAll.length()==0?gateway:routerAll.toString();
                r.extra=extraText(r);
                r.text=(r.type==2?"Адрес предложен. Аренда не запрошена.":"Аренда подтверждена.")
                    +"\nIP "+ip(b,p+16)+"\nМаска "+mask+"\nШлюз "+gateway+"\nDNS "+dns+"\nСервер "+server;
                return r;
            }
            if(i>=end)return null;
            int len=b[i++]&255;
            if(i+len>end)return null;
            if(tag==53){
                if(type || len!=1 || (b[i]!=2 && b[i]!=5 && b[i]!=6))return null;
                type=true;
                r.type=b[i];
            }else if(tag==51){
                if(len!=4 || r.duration!=0 || (word(b,i)==0 && word(b,i+2)==0))return null;
                r.duration=((long)word(b,i)<<16)+word(b,i+2);
            }else if((tag==58 || tag==59) && len==4){
                long seconds=((long)word(b,i)<<16)+word(b,i+2);
                if(tag==58)r.t1=seconds;else r.t2=seconds;
            }else if(tag==54){
                if(server!=null || len!=4 || b[i]==0 || b[i]==127 || (b[i]&255)>=224)return null;
                server=ip(b,i);
                r.server=Arrays.copyOfRange(b,i,i+4);
            }else if(tag==1){
                if(len!=4 || r.mask!=null)return null;
                r.mask=Arrays.copyOfRange(b,i,i+4);
                mask=ip(b,i);
            }else if(tag==3 || tag==6){
                if(len==0 || len%4!=0)return null;
                if(tag==3){
                    if(r.router==null){
                        r.router=Arrays.copyOfRange(b,i,i+4);
                        gateway=ip(b,i);
                    }
                    for(int at=0;at<len;at+=4){
                        if(routerAll.length()>0)routerAll.append(", ");
                        routerAll.append(ip(b,i+at));
                    }
                }
                else {
                    dns=ip(b,i)+(len>=8?", "+ip(b,i+4):"");
                    r.dns=dns;
                    for(int at=0;at<len;at+=4){
                        if(dnsAll.length()>0)dnsAll.append(", ");
                        dnsAll.append(ip(b,i+at));
                    }
                    r.dns=dnsAll.toString();
                    dns=r.dns;
                }
            }else if(tag==15){
                r.domain=ascii(b,i,len);
            }else if(tag==26 && len==2){
                r.mtu=String.valueOf(word(b,i));
            }else if(tag==42){
                if(len==0 || len%4!=0)return null;
                for(int at=0;at<len;at+=4){
                    if(ntpAll.length()>0)ntpAll.append(", ");
                    ntpAll.append(ip(b,i+at));
                }
                r.ntp=ntpAll.toString();
            }else if(tag==121){
                r.routes="есть";
            }
            i+=len;
        }
        return null;
    }

    private static String extraText(Reply r){
        StringBuilder s=new StringBuilder();
        s.append("Домен · ").append(missing(r.domain)).append('\n');
        s.append("MTU · ").append(missing(r.mtu)).append('\n');
        s.append("Маршруты · ").append(missing(r.routes)).append('\n');
        s.append("NTP · ").append(missing(r.ntp)).append('\n');
        s.append("T1 · ").append(r.t1==0?"не предоставлен сервером":r.t1+" с").append('\n');
        s.append("T2 · ").append(r.t2==0?"не предоставлен сервером":r.t2+" с");
        return s.toString();
    }
    private static String missing(String value){
        return value==null||value.isEmpty()?"не предоставлен сервером":value;
    }
    private static String ascii(byte[] b,int at,int len){
        if(len<=0)return "";
        StringBuilder s=new StringBuilder();
        for(int i=0;i<len;i++){
            int v=b[at+i]&255;
            if(v<32 || v>126)return "";
            s.append((char)v);
        }
        return s.toString();
    }
    private String describeOffer(Reply r,long replyMs){
        Seen seen=offers.isEmpty()?new Seen(r,replyMs,replyMs,1):offers.get(offers.size()-1);
        StringBuilder s=new StringBuilder("Предложение DHCP");
        s.append("\nIP ").append(seen.ip);
        s.append("\nМаска ").append(seen.mask);
        s.append("\nCIDR ").append(seen.cidr);
        s.append("\nШлюз ").append(seen.gateway);
        s.append("\nСервер ").append(seen.server);
        s.append("\nDNS ").append(seen.dns);
        s.append("\nАренда ").append(seen.lease);
        s.append("\nMAC ").append(seen.mac);
        s.append("\nОтвет DHCP ").append(seen.replyMs).append(" мс");
        s.append("\nот начала ").append(seen.firstMs).append(" мс");
        s.append(" · от запроса ").append(seen.replyMs).append(" мс");
        s.append(" · DISCOVER ").append(seen.discover);
        if(firstUsbAt>0)s.append("\nПервый кадр USB · ").append(firstUsbAt).append(" мс");
        if(run.link!=null && !run.link.isEmpty())s.append("\nЛинк ").append(run.link);
        s.append("\nАренда не запрошена.");
        if(seen.extra!=null && !seen.extra.isEmpty())s.append('\n').append(seen.extra);
        return s.toString();
    }
    static byte[] message(byte[] original,Reply r,boolean release){
        byte[] q=original.clone();
        Arrays.fill(q,285,q.length,(byte)0);
        q[284]=(byte)(release?7:3);
        q[285]=54; q[286]=4;
        System.arraycopy(r.server,0,q,287,4);
        if(release){
            System.arraycopy(r.mac,0,q,0,6);
            System.arraycopy(r.address,0,q,26,4);
            System.arraycopy(r.server,0,q,30,4);
            System.arraycopy(r.address,0,q,54,4);
            put(q,50,0);
            put(q,52,0);
            put(q,24,0);
            put(q,24,~sum(q,14,20,0));
            q[291]=-1;
        }else{
            q[291]=50; q[292]=4;
            System.arraycopy(r.address,0,q,293,4);
            System.arraycopy(original,285,q,297,6);
        }
        return q;
    }

    private String gateway(byte[] buffer, Reply ack, byte[] client){
        if (run.cancelled()) return "Проверка остановлена.";
        if (ack.router == null) return "Шлюз не указан в подтверждении DHCP.";
        if (ack.mask == null) return "Маска не указана в подтверждении DHCP.";
        if (!GatewayFrames.onLink(ack.address,ack.mask,ack.router))
            return "Проверьте маску и адрес шлюза. Ping пропущен.";
        if (ack.duration < 30) return "Аренда короче 30 с. Ping пропущен.";
        GatewayFrames frames=new GatewayFrames(client,ack.address,ack.router);
        return new GatewayCheck(input,output,run,frames,clock).test(buffer);
    }

    // Renew with ciaddr and a fresh transaction ID, without options 50 and 54.
    static byte[] renew(byte[] original,Reply ack,boolean broadcast){
        byte[] q=message(original,ack,true);
        q[284]=3;
        System.arraycopy(original,285,q,285,6);
        for(int i=49;i>=46;i--)if(++q[i]!=0)break;
        if(broadcast){
            Arrays.fill(q,0,6,(byte)-1);
            Arrays.fill(q,30,34,(byte)-1);
            put(q,24,0);
            put(q,24,~sum(q,14,20,0));
        }
        return q;
    }

    private void hold(byte[] buffer,byte[] original,Reply ack,long start){
        boolean release=true;
        int renewals=0, fastErrors=0;
        byte[] mac=adapter!=null?adapter:Arrays.copyOfRange(original,6,12);
        run.ipv4=ip(ack.address,0);
        try {
            while(true){
                long lifetime=ack.duration==0xffffffffL?Long.MAX_VALUE:ack.duration*1000;
                long t2=ack.t2>0 && ack.t2<ack.duration?ack.t2*1000:lifetime/8*7;
                long t1=ack.t1>0 && ack.t1*1000<t2?ack.t1*1000:(lifetime/2<t2?lifetime/2:t2/2);
                if(lifetime==Long.MAX_VALUE)t1=t2=lifetime;
                long next=t1;
                byte[] pending=null;
                boolean broadcast=false;
                result=ack.text+"\nПродлений "+renewals;
                run.stage("DHCP · адрес получен\n"+result+"\nСрок аренды "+
                        (lifetime==Long.MAX_VALUE?"без ограничения":ack.duration+" с"));
                while(true){
                    long elapsed=(clock.getAsLong()-start)/1000000;
                    if(elapsed>=lifetime){
                        release=false;
                        result="Срок аренды истёк. Продление не подтверждено.";
                        return;
                    }
                    if(run.cancelled()){result="Сеанс завершён.\nПоследний IP "+ip(ack.address,0)+"\nПродлений "+renewals;return;}
                    if(elapsed>=next){
                        boolean rebind=elapsed>=t2;
                        if(pending==null || rebind!=broadcast){
                            broadcast=rebind;
                            pending=renew(original,ack,broadcast);
                            run.stage("Продлеваем аренду · "+ip(ack.address,0));
                        }
                        if(output.send(pending)!=pending.length){result="Не удалось отправить запрос продления.";return;}
                        long limit=broadcast?lifetime:t2;
                        next=Math.min(limit,elapsed+Math.max(60000,(limit-elapsed)/2));
                    }
                    int wait=(int)Math.min(300,next-elapsed);
                    long before=clock.getAsLong();
                    IptvAttach.pump(run,output,mac,ack.address,clock);
                    IptvScanAttach.pump(run,output,mac,ack.address,clock);
                    IptvAutoAttach.pump(run,output,mac,ack.address,clock);
                    int n=input.read(buffer,wait);
                    if(n>0){
                        IptvAttach.frame(run,buffer,n,clock.getAsLong());
                        IptvScanAttach.frame(run,buffer,n,clock.getAsLong());
                        IptvAutoAttach.frame(run,buffer,n,clock.getAsLong());
                    }
                    if(UsbRead.immediateMiss(n,clock.getAsLong()-before)){
                        fastErrors++;
                        if(fastErrors==1)run.stage("DHCP · пустой ответ USB пришёл сразу. Сеанс не останавливается.");
                    }else fastErrors=0;
                    if(n<=0 || pending==null)continue;
                    Reply r=parse(buffer,n,pending);
                    if(r==null || !r.direct || (!broadcast && (!Arrays.equals(ack.server,r.server)
                            || !Arrays.equals(ack.mac,r.mac))))continue;
                    if(r.type==6){release=false;result="Продление отклонено (DHCPNAK).";return;}
                    if(r.type!=5 || r.duration==0 || !Arrays.equals(ack.address,r.address))continue;
                    original=pending;
                    ack=r;
                    start=clock.getAsLong();
                    renewals++;
                    break;
                }
            }
        } catch(RuntimeException e){
            result="Сеанс DHCP прерван при обмене по USB.";
        } finally {
            IptvAttach.halt(run);
            IptvScanAttach.halt(run);
            IptvAutoAttach.halt(run);
            if(release){
                byte[] frame=message(original,ack,true);
                boolean sent=false;
                try {sent=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
                result+=sent?"\nDHCPRELEASE передан в USB.":"\nНе удалось отправить DHCPRELEASE.";
            }
        }
    }

    private void confirmed(byte[] buffer, byte[] request, Reply ack){
        result=ack.text+"\nСрок аренды "+(ack.duration==0xffffffffL?"без ограничения":ack.duration+" с");
        // Always try to return this exact lease, including on cancellation and USB errors.
        try {
            if (run.mode==Mode.GATEWAY) {
                result+="\n"+gateway(buffer,ack,Arrays.copyOfRange(request,6,12));
                if (adapter==null) result+="\nВременный MAC. Адаптер может фильтровать ответы.";
            } else if (run.cancelled()) result+="\nПроверка остановлена.";
        } catch (RuntimeException e) {
            result+="\nПроверка шлюза прервалась при обмене по USB.";
        } finally {
            byte[] release=message(request,ack,true);
            boolean sent=false;
            try { sent=output.send(release)==release.length; } catch(RuntimeException ignored){}
            result+=sent?"\nDHCPRELEASE передан в USB.":"\nНе удалось отправить DHCPRELEASE.";
        }
    }

    public int read(byte[] b,int timeout){
        if(run.cancelled()){result="Проверка остановлена.";return 0;}
        byte[] request=discover();
        boolean operator=run.mode==Mode.OPERATOR;
        if(EcmAddress.unicast(adapter)){
            System.arraycopy(adapter,0,request,6,6);
            System.arraycopy(adapter,0,request,70,6);
        }
        run.stage(collect()?"Собираем предложения DHCP":"Ждём предложение DHCP");
        result="Не удалось отправить запрос по USB.";
        if(output.send(request)!=request.length)return -1;
        Reply selected=null;
        long start=clock.getAsLong();
        startedNs=start;
        result="Подходящего предложения DHCP не получено.";
        long first=start,firstUsb=0;
        int discoverNo=1;
        boolean retry=operator || run.mode==Mode.OFFER || run.mode==Mode.CONNECT || run.mode==Mode.CHECK || run.mode==Mode.RATE || run.mode==Mode.IPTV;
        if(operator)result="Оператор не определён. Нет подходящего предложения DHCP.";
        int last=0;
        for(int k=0;k<2048;k++){
            // After REQUEST wait for the ACK even on cancellation so we can release it.
            if(run.mode==Mode.CHECK && run.deadlineNs>0 && clock.getAsLong()>=run.deadlineNs){
                result="Проверка завершена по пределу 60 с.";
                return last;
            }
            if(selected==null && run.cancelled()){
                result=collect() && !offers.isEmpty()?describeOffers((clock.getAsLong()-first)/1000000)+"\nПроверка остановлена.":"Проверка остановлена.";
                return last;
            }
            int left=timeout-(int)((clock.getAsLong()-start)/1000000);
            if(left<=0){
                if(collect() && lanReady()){
                    if(finishLan(first))return last;
                    start=clock.getAsLong();
                    k=-1;
                    continue;
                }
                if(collect() && !offers.isEmpty())break;
                if(!retry)break;
                retry=false;
                run.stage("Повторный запрос DHCP");
                if(run.cancelled()){result="Проверка остановлена.";return last;}
                put(request,50,timeout/1000);
                if(output.send(request)!=request.length){result="Ошибка повторной отправки по USB.";return -1;}
                start=clock.getAsLong();
                discoverNo=2;
                k=-1;
                continue;
            }
            int n=input.read(b,Math.min(left,300));
            if(n<=0)continue;
            if(firstUsb==0){firstUsb=clock.getAsLong();firstUsbAt=(firstUsb-first)/1000000;}
            Reply r=parse(b,n,request);
            if(r==null)continue;
            if(selected==null){
                if(r.type!=2)continue;
                last=n;
                if(collect()){
                    remember(r,(clock.getAsLong()-first)/1000000,(clock.getAsLong()-start)/1000000,discoverNo);
                    if(finishLan(first))return last;
                    continue;
                }
                long replyMs=(clock.getAsLong()-first)/1000000;
                if(run.mode==Mode.OFFER){
                    remember(r,replyMs,(clock.getAsLong()-start)/1000000,discoverNo);
                    result=describeOffer(r,replyMs);
                    return n;
                }
                result=r.text+"\nОтвет DHCP за "+replyMs+" мс";
                if(run.cancelled())return n;
                if(!r.direct){result+="\nДля аренды нужен прямой ответ роутера.";return n;}
                selected=r;
                byte[] select=message(request,r,false);
                result="Не удалось передать DHCPREQUEST.";
                run.stage("Ждём подтверждение аренды");
                if(output.send(select)!=select.length)return -1;
                result="Предложение получено. Подтверждения аренды нет.";
                start=clock.getAsLong();
                k=-1;
                continue;
            }
            if(!Arrays.equals(selected.server,r.server) || !r.direct || !Arrays.equals(selected.mac,r.mac))continue;
            if(r.type==6){result="Сервер отклонил запрос аренды (DHCPNAK).";return n;}
            if(r.type!=5 || !Arrays.equals(selected.address,r.address) || r.duration==0)continue;
            if(run.mode==Mode.CHECK){
                result=new LanCheck(input,output,run,clock).open(b,request,r,Arrays.copyOfRange(request,6,12),first);
            }else if(run.mode==Mode.RATE){
                result=new UsbRateCheck(input,output,run,clock).open(b,request,r,Arrays.copyOfRange(request,6,12),first);
            }else if(run.mode==Mode.IPTV){
                LinkHub.note("IPTV · аренда DHCP получена · "+ip(r.address,0));
                LinkHub.note("IPTV · аренда удерживается до остановки проверки");
                String iptv=run.iptvAuto!=null
                    ?new IptvAutoSession(input,output,run,Arrays.copyOfRange(request,6,12),r.address,clock).open(b)
                    :run.iptvScan!=null
                    ?new IptvScanSession(input,output,run,Arrays.copyOfRange(request,6,12),r.address,clock).open(b)
                    :new IptvSession(input,output,run,Arrays.copyOfRange(request,6,12),r.address,clock).open(b);
                confirmed(b,request,r);
                LinkHub.note("IPTV · DHCPRELEASE после остановки проверки");
                result=iptv+"\n"+result;
            }else if(run.mode==Mode.CONNECT){
                if(run.lan && !DhcpInternet.routeReady(r.router,r.mask)){
                    run.stage("Аренда получена. Для интернета нужны маска и шлюз. Вымышленные параметры не подставлены.");
                    hold(b,request,r,start);
                    result="Аренда получена. Для интернета нужны маска и шлюз. Вымышленные параметры не подставлены.\n"+result;
                }else if(run.lan){
                    result=new LanSession(input,output,run,clock).open(b,request,r,Arrays.copyOfRange(request,6,12),start);
                    if(LanSession.REBIND.equals(result) && !run.cancelled()){
                        selected=null;
                        request=discover();
                        if(EcmAddress.unicast(adapter)){
                            System.arraycopy(adapter,0,request,6,6);
                            System.arraycopy(adapter,0,request,70,6);
                        }
                        run.stage("Повторное получение аренды DHCP");
                        if(output.send(request)!=request.length){result="Не удалось отправить запрос по USB.";return -1;}
                        start=clock.getAsLong();
                        retry=true;
                        continue;
                    }
                }else hold(b,request,r,start);
            }
            else confirmed(b,request,r);
            return n;
        }
        if(collect()){
            if(lanReady() && finishLan(first))return last;
            result=describeOffers((clock.getAsLong()-first)/1000000);
            if(run.cancelled())result+="\nПроверка остановлена.";
            return last;
        }
        if(selected!=null)result+=" Не удалось проверить освобождение адреса.";
        return 0;
    }

    public String summary(){return result;}

    private boolean lanReady(){
        return LanClassify.evaluate(offers,OperatorBook.current).high;
    }

    private boolean finishLan(long first){
        LanClassify.Verdict verdict=LanClassify.evaluate(offers,OperatorBook.current);
        if(!verdict.high){
            lanWatchNs=0;
            return false;
        }
        long now=clock.getAsLong();
        if(lanWatchNs==0){
            lanWatchNs=now;
            run.stage("Проверяем признаки локальной сети");
            return false;
        }
        if(now-lanWatchNs<1_500_000_000L)return false;
        lanEarly=true;
        long elapsed=(now-startedNs)/1000000;
        result=LanClassify.report(verdict,describeOffers((now-first)/1000000),elapsed,true);
        run.stage("Локальная сеть");
        return true;
    }
}
