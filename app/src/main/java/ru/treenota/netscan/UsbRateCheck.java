package ru.treenota.netscan;

import java.util.Arrays;

/** Isolated AX88179B load: ICMP to the gateway at 1, 5 and 20 requests per second. */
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
                        next=now+gap;
                        show(started,rate,sent,replies);
                    }
                    int wait=(int)Math.max(1,Math.min(20,(next-clock.getAsLong())/1_000_000L));
                    int n=input.read(buffer,wait);
                    now=clock.getAsLong();
                    if(n<=0)continue;
                    if(path.asksUs(buffer,n))
                        send(path.arp(Arrays.copyOfRange(buffer,28,32),true,Arrays.copyOfRange(buffer,22,28)),path);
                    byte[] ip=path.unwrap(buffer,n,now);
                    if(ip!=null && path.echoReply(ip,ip.length,ID,-1,path.gateway)){
                        int got=Dhcp.word(ip,26);
                        if(got>0 && got<heard.length && !heard[got]){heard[got]=true;replies++;}
                    }
                }
            }
        }catch(RuntimeException e){
            return finish("Испытание прервано при обмене по USB.",path,started,sent,replies,seq);
        }finally{
            if(!stopped())released=send(Dhcp.message(request,ack,true),path);
            else note("DHCPRELEASE пропущен при остановке.");
        }
        String why=stopped()?"Испытание отменено.":"Испытание USB завершено.";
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
    private String finish(String why,LanPath path,long started,int sent,int replies,int seq){
        String text=why+"\nВремя · "+elapsed(started)+" с"
            +"\nУспешных отправок "+sent+" · ответов "+replies+" · запросов подготовлено "+Math.max(0,seq-1)
            +(path==null?"":"\n"+path.stats());
        note(why);
        note("Успешных отправок "+sent+" · ответов "+replies);
        run.stage(text);
        return text;
    }
    private long elapsed(long started){return Math.max(0,(clock.getAsLong()-started)/1000000000L);}
    private static void note(String line){LinkHub.note(line);}
}
