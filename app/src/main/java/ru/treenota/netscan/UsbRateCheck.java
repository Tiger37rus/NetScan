package ru.treenota.netscan;

import java.util.Arrays;

/** Isolated USB load: ICMP to the gateway at 1, 5 and 20 requests per second. */
final class UsbRateCheck {
    static final int ID=0x4e54;
    static final int[] SECONDS={20,20,20};
    static final int[] RATES={1,5,20};
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final java.util.function.LongSupplier clock;
    private final int[] seconds,rates;
    UsbRateCheck(EcmTrial.Input input,LanMarker.Output output,CableRun run,java.util.function.LongSupplier clock){
        this(input,output,run,clock,SECONDS,RATES);
    }
    UsbRateCheck(EcmTrial.Input input,LanMarker.Output output,CableRun run,java.util.function.LongSupplier clock,int[] seconds,int[] rates){
        this.input=input;this.output=output;this.run=run;this.clock=clock;
        this.seconds=seconds;this.rates=rates;
    }
    String open(byte[] buffer,byte[] request,Dhcp.Reply ack,byte[] client,long started){
        if(ack.router==null || ack.mask==null)return finish("Для испытания нужны маска и шлюз.",null,started,0,0,0);
        byte[] dns1=ack.dns==null?new byte[4]:LanPath.parse(ack.dns.split(",")[0]);
        int mtu=1500;
        try{if(ack.mtu!=null)mtu=Integer.parseInt(ack.mtu);}catch(RuntimeException ignored){}
        LanPath path=new LanPath(client,ack.address,ack.mask,ack.router,dns1,new byte[4],mtu);
        run.ipv4=Dhcp.ip(ack.address,0);
        run.mask=Dhcp.ip(ack.mask,0);
        run.gateway=Dhcp.ip(ack.router,0);
        run.server=ack.server==null?"":Dhcp.ip(ack.server,0);
        run.dns=ack.dns==null?"":ack.dns;
        int sent=0,replies=0,seq=1;
        boolean[] heard=new boolean[2048];
        boolean released=false;
        Tick tick=new Tick(clock.getAsLong());
        tick.lastReplyAt=clock.getAsLong();
        note("Этап · аренда DHCP получена · "+elapsed(started)+" с");
        try{
            if(!arp(path,ack.router,buffer,started))
                return finish("MAC шлюза не получен. Нагрузка не запускалась.",path,started,sent,replies,seq);
            for(int phase=0;phase<rates.length && !stopped();phase++){
                int rate=rates[phase];
                long phaseEnd=clock.getAsLong()+seconds[phase]*1_000_000_000L;
                long gap=1_000_000_000L/Math.max(1,rate);
                long next=clock.getAsLong();
                note("Этап · "+rate+" запрос/с · "+seconds[phase]+" с");
                show(started,rate,sent,replies);
                while(!stopped() && clock.getAsLong()<phaseEnd){
                    long now=clock.getAsLong();
                    if(now>=next){
                        byte[] ip=path.echo(path.gateway,ID,seq);
                        byte[] frame=path.wrap(ip,ip.length,now);
                        if(frame==null){
                            note("Ping шлюза · нет MAC, запрос не отправлен");
                            return finish("MAC шлюза потерян. Испытание остановлено.",path,started,sent,replies,seq);
                        }
                        if(!send(frame,path)){
                            note("Первая ошибка Bulk OUT. Новые кадры больше не отправляются.");
                            return finish("Испытание остановлено после первой ошибки Bulk OUT.",path,started,sent,replies,seq);
                        }
                        sent++;
                        seq++;
                        tick.sentSinceReply++;
                        next=now+gap;
                        show(started,rate,sent,replies);
                    }
                    int wait=(int)Math.max(1,Math.min(20,(next-clock.getAsLong())/1_000_000L));
                    int n=input.read(buffer,wait);
                    now=clock.getAsLong();
                    if(n>0)tick.frames++;
                    maybeSecond(tick,sent,replies,path,started);
                    if(n<=0)continue;
                    if(path.asksUs(buffer,n))
                        send(path.arp(Arrays.copyOfRange(buffer,28,32),true,Arrays.copyOfRange(buffer,22,28)),path);
                    byte[] ip=path.unwrap(buffer,n,now);
                    if(ip!=null && path.echoReply(ip,ip.length,ID,-1,path.gateway)){
                        int got=Dhcp.word(ip,26);
                        if(got>0 && got<heard.length && !heard[got]){
                            heard[got]=true;
                            replies++;
                            tick.sentSinceReply=0;
                            tick.lastReplyAt=now;
                        }
                    }
                }
            }
        }catch(RuntimeException e){
            return finish("Испытание прервано при обмене по USB.",path,started,sent,replies,seq);
        }finally{
            if(!stopped())released=send(Dhcp.message(request,ack,true),path);
            else note("DHCPRELEASE пропущен при остановке.");
        }
        String why=verdict(stopped(),sent,replies,path);
        return finish(why+(released?" DHCPRELEASE передан в USB.":" DHCPRELEASE не отправлен."),path,started,sent,replies,seq);
    }
    private boolean arp(LanPath path,byte[] gateway,byte[] buffer,long started){
        send(path.arp(gateway,false,null),path);
        note("ARP · запрос шлюза · "+Dhcp.ip(path.local,0)+" → "+Dhcp.ip(gateway,0));
        long until=clock.getAsLong()+3_000_000_000L;
        while(!stopped() && clock.getAsLong()<until){
            int n=input.read(buffer,200);
            long now=clock.getAsLong();
            if(n<42)continue;
            if(Dhcp.word(buffer,12)==0x0806 && Dhcp.word(buffer,20)==2
                    && Arrays.equals(Arrays.copyOfRange(buffer,28,32),gateway)){
                path.learn(gateway,Arrays.copyOfRange(buffer,22,28),now);
                note("ARP · ответ получен · MAC "+AsixPort.macText(Arrays.copyOfRange(buffer,6,12)));
                show(started,0,0,0);
                return true;
            }
        }
        return path.cached(gateway,clock.getAsLong())!=null;
    }
    private boolean send(byte[] frame,LanPath path){
        if(frame==null || stopped())return false;
        boolean ok=false;
        try{ok=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
        path.sent(ok);
        return ok;
    }
    private boolean stopped(){return run.cancelled() || LinkHub.haltIo;}
    private void show(long started,int rate,int sent,int replies){
        run.stage("Испытание USB · "+elapsed(started)+" с"
            +(rate>0?" · "+rate+" запрос/с":"")
            +"\nОтправлено "+sent+" · ответов "+replies);
    }
    static String verdict(boolean stopped,int sent,int replies,LanPath path){
        int lost=Math.max(0,sent-replies);
        int usb=path==null?0:path.usbFail;
        if(stopped)return "Испытание остановлено.";
        if(usb>0)return "Испытание закончено по времени. Есть ошибки USB. Передача данных неуспешна.";
        if(sent<=0)return "Испытание закончено по времени. Запросы не отправлялись.";
        if(replies<sent)return "Испытание закончено по времени. Передача данных неуспешна · потери "+lost+" из "+sent+".";
        return "Испытание USB успешно. Передача данных подтверждена.";
    }
    static int lossPercentTenths(int sent,int replies){
        if(sent<=0)return 0;
        return (Math.max(0,sent-replies)*1000)/sent;
    }
    private String finish(String why,LanPath path,long started,int sent,int replies,int seq){
        int lost=Math.max(0,sent-replies);
        int tenths=lossPercentTenths(sent,replies);
        int usb=path==null?0:path.usbFail;
        String text=why+"\nВремя · "+elapsed(started)+" с"
            +"\nУспешных отправок "+sent+" · ответов "+replies+" · потерь "+lost
            +" · "+(tenths/10)+"."+(tenths%10)+"% · ошибок USB "+usb
            +" · запросов подготовлено "+Math.max(0,seq-1)
            +(path==null?"":"\n"+path.stats());
        note(why);
        note("Успешных отправок "+sent+" · ответов "+replies+" · потерь "+lost+" · ошибок USB "+usb);
        run.stage(text);
        return text;
    }
    private long elapsed(long started){return Math.max(0,(clock.getAsLong()-started)/1000000000L);}
    private static void note(String line){LinkHub.note(line);}
    private void maybeSecond(Tick tick,int sent,int replies,LanPath path,long started){
        long now=clock.getAsLong();
        if(now-tick.mark<1_000_000_000L)return;
        UsbPulse pulse=LinkHub.pulse;
        int frames=tick.frames;
        int done=pulse==null?0:pulse.usbDone();
        int active=pulse==null?0:pulse.active();
        int activeTx=pulse==null?0:pulse.activeTx();
        int queueErrors=pulse==null?0:pulse.queueErrors();
        int timeouts=pulse==null?0:pulse.timeouts();
        int waits=pulse==null?0:pulse.waitCalls();
        long waited=pulse==null?0:pulse.waitMs();
        int early=pulse==null?0:pulse.earlyTimeouts();
        long dwell=pulse==null?0:pulse.queueDwellMs();
        long lastRx=pulse==null?-1:pulse.lastRxAgoMs();
        int tx=pulse==null?(path==null?0:path.usbFail):pulse.txErrors();
        note("Секунда "+elapsed(started)
            +" · ICMP отправлено "+(sent-tick.sent)
            +" · новых ответов "+(replies-tick.replies)
            +" · кадров Ethernet "+(frames-tick.frames0)
            +" · UsbRequest завершено "+Math.max(0,done-tick.done)
            +" · активных RX "+active
            +" · активных TX "+activeTx
            +" · ошибок постановки "+Math.max(0,queueErrors-tick.queueErrors)
            +" · тайм-аутов "+Math.max(0,timeouts-tick.timeouts)
            +" · requestWait "+Math.max(0,waits-tick.waits)
            +" · ожидание "+Math.max(0,waited-tick.waited)+" мс"
            +" · ранних тайм-аутов "+Math.max(0,early-tick.early)
            +" · в очереди "+(done==tick.done?0:Math.max(0,dwell-tick.dwell)/(Math.max(1,done-tick.done)))+" мс"
            +" · с последнего RX "+(lastRx<0?"нет":lastRx+" мс")
            +" · ошибок Bulk OUT "+tx);
        tick.mark=now;
        tick.sent=sent;
        tick.replies=replies;
        tick.frames0=frames;
        tick.done=done;
        tick.queueErrors=queueErrors;
        tick.timeouts=timeouts;
        tick.waits=waits;
        tick.waited=waited;
        tick.early=early;
        tick.dwell=dwell;
        if(!tick.rxStopped && lastRx>=1000){
            tick.rxStopped=true;
            note("Успешный RX прекратился · "+lastRx+" мс назад");
        }
        if(pulse==null || !pulse.recoverEnabled())return;
        long replyAgo=tick.lastReplyAt<=0?AsixRxRecover.SILENCE_MS:(now-tick.lastReplyAt)/1_000_000L;
        if(!AsixRxRecover.confirmedStop(!stopped(),pulse.usbPresent(),LinkHub.asyncRx,true,
                pulse.recovering(),tick.sentSinceReply,replyAgo,lastRx))return;
        String result=pulse.tryRecover("нет новых ответов при продолжающейся отправке");
        if(result!=null && !result.isEmpty())note(result);
    }
    private static final class Tick {
        long mark,lastReplyAt;
        int sent,replies,frames,frames0,done,queueErrors,timeouts,sentSinceReply,waits,early;
        long waited,dwell;
        boolean rxStopped;
        Tick(long mark){this.mark=mark;}
    }
}
