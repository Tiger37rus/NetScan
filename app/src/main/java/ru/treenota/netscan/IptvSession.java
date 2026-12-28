package ru.treenota.netscan;

/** One multicast membership at a time on the existing Ethernet pipe. No DHCP and no VPN. */
final class IptvSession {
    private final EcmTrial.Input input;
    private final CableRun run;
    private final IptvMembership membership;
    private final byte[] local;
    private final java.util.function.LongSupplier clock;
    private IptvChannel current;
    IptvSession(EcmTrial.Input input,LanMarker.Output output,CableRun run,byte[] mac,byte[] local,
                java.util.function.LongSupplier clock){
        this.input=input;this.run=run;this.local=local;this.clock=clock;
        membership=new IptvMembership(run.igmpMode,output,mac,local);
    }
    EcmTrial.Input input(){
        return new EcmTrial.Input(){
            String result;
            public int read(byte[] b,int timeout){
                result=open(b);
                return 0;
            }
            public String summary(){return result;}
        };
    }
    String open(byte[] buffer){
        if(run.iptv==null)return "Канал не выбран.";
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0)
            return "Нет адреса IPv4. Произвольный адрес не подставлен.";
        current=run.iptv;
        IptvMeter meter=new IptvMeter(current,clock.getAsLong());
        run.iptvPipe.open();
        meter.tap=run.iptvPipe;meter.membership=membership;
        run.iptvPlay.start(clock.getAsLong());
        LinkHub.note("IPTV · конфигурация "+IptvAddress.text(local));
        LinkHub.note("IPTV · источник IGMP "+IptvAddress.text(local));
        if(!join(current))return "Не удалось отправить подписку IGMP.";
        run.stage(meter.report());
        PhyWatch phy=new PhyWatch(run.phy);
        try{
            while(!run.cancelled() && !LinkHub.haltIo){
                if(run.iptv!=null && !run.iptv.key().equals(current.key())){
                    membership.leave();
                    current=run.iptv;
                    run.iptvPipe.clear();
                    meter=new IptvMeter(current,clock.getAsLong());
                    meter.tap=run.iptvPipe;meter.membership=membership;
                    run.iptvPlay.start(clock.getAsLong());
                    if(!join(current))return "Не удалось переключить канал.";
                }
                long now=clock.getAsLong();
                membership.tick(now);
                phy.poll(run,now);
                boolean down=PhyWatch.down(run);
                run.waitLink=down;
                meter.tick(now,down,false,run.iptvContinue);
                int n=input.read(buffer,down?40:200);
                now=clock.getAsLong();
                if(n>0){
                    feed(meter,buffer,n,now);
                    meter.tick(now,down,false,run.iptvContinue);
                    if(meter.packets>0)run.iptvPlay.receiving();
                    if(run.iptvPipe.encrypted())run.iptvPlay.encrypted();
                    run.iptvPlay.table(run.iptvPipe.video(),run.iptvPipe.audio());
                    run.iptvPlay.all(run.iptvPipe.allVideo(),run.iptvPipe.allAudio());
                }
                if(down && meter.firstNs>0)run.iptvPlay.interrupted();
                if(meter.state==IptvMeter.State.TIMEOUT && !run.iptvContinue){
                    run.stage(meter.report()+"\nМожно продолжить ожидание.");
                    while(!run.cancelled() && !run.iptvContinue && !LinkHub.haltIo){
                        int extra=input.read(buffer,200);
                        if(extra>0){feed(meter,buffer,extra,clock.getAsLong());break;}
                    }
                    if(!run.iptvContinue && meter.firstNs==0)break;
                }
                if(meter.reportDue(now))run.stage(meter.report());
            }
        }finally{
            membership.leave();
            meter.tick(clock.getAsLong(),false,true,run.iptvContinue);
            run.iptvPipe.close();
            run.iptvPlay.stop();
            run.waitLink=false;
            run.stage(meter.report());
        }
        return meter.report();
    }
    private void feed(IptvMeter meter,byte[] frame,int n,long now){
        byte[] ip=ipv4(frame,n);
        if(ip!=null){
            int kind=Igmp.type(ip,ip.length);
            String version=Igmp.version(kind);
            if(!version.isEmpty()){
                meter.igmp.add(version);
                if(kind==Igmp.QUERY)LinkHub.note("IPTV · получен IGMP Query · "+Igmp.queryVersion(ip,ip.length));
            }
            membership.query(ip,now);
        }
        long before=meter.packets;
        int drops=meter.dropped;
        meter.frame(frame,n,now);
        if(meter.packets>before && before==0)LinkHub.note("IPTV · получен первый multicast-кадр");
        else if(meter.dropped>drops && meter.packets==0 && meter.dropNote.isEmpty()){
            meter.dropNote=meter.lastDrop;
            LinkHub.note("IPTV · UDP не выбранный поток · "+meter.lastDrop);
        }
    }
    private boolean join(IptvChannel channel){
        boolean ok=membership.join(channel.group,channel.source,clock.getAsLong());
        LinkHub.note("IPTV · "+membership.description()+". Отправка не подтверждает приём подписки коммутатором.");
        return ok;
    }
    static byte[] ipv4(byte[] frame,int n){
        return IptvParse.ipv4(frame,n);
    }
}
