package ru.treenota.netscan;

/** IPTV on an already running Ethernet session. The session keeps the only USB reader. */
final class IptvAttach {
    private final CableRun run;
    private final LanMarker.Output output;
    private final byte[] mac,local;
    private final java.util.function.LongSupplier clock;
    private IptvChannel current;
    private IptvMeter meter;
    private IptvAttach(CableRun run,LanMarker.Output output,byte[] mac,byte[] local,
                       java.util.function.LongSupplier clock){
        this.run=run;this.output=output;this.mac=mac;this.local=local;this.clock=clock;
    }
    static void pump(CableRun run,LanMarker.Output output,byte[] mac,byte[] local,
                     java.util.function.LongSupplier clock){
        if(run==null)return;
        if(run.iptv==null){
            if(run.iptvAttach!=null)run.iptvAttach.stop();
            return;
        }
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0){
            run.iptvReport="Нет адреса IPv4. Произвольный адрес не подставлен.";
            return;
        }
        if(run.iptvAttach==null){
            run.iptvAttach=new IptvAttach(run,output,mac,local,clock);
            run.iptvAttach.start(run.iptv);
        }else if(!run.iptv.key().equals(run.iptvAttach.current.key())){
            run.iptvAttach.leave();
            run.iptvPipe.clear();
            run.iptvAttach.start(run.iptv);
        }
        long now=clock.getAsLong();
        run.iptvAttach.meter.tick(now,PhyWatch.down(run),false,run.iptvContinue);
        if(run.iptvAttach.meter.reportDue(now))run.iptvReport=run.iptvAttach.meter.report();
        run.iptvLive=true;
        run.iptvWantFilter=true;
    }
    static void frame(CableRun run,byte[] buffer,int n,long now){
        if(run==null || run.iptvAttach==null)return;
        run.iptvAttach.feed(buffer,n,now);
    }
    static void halt(CableRun run){
        if(run!=null && run.iptvAttach!=null)run.iptvAttach.stop();
        if(run!=null){run.iptv=null;run.iptvLive=false;run.iptvWantFilter=false;}
    }
    private void start(IptvChannel channel){
        current=channel;
        meter=new IptvMeter(channel,clock.getAsLong());
        run.iptvPipe.open();
        meter.tap=run.iptvPipe;
        run.iptvPlay.start(clock.getAsLong());
        LinkHub.note("IPTV · конфигурация "+IptvAddress.text(local));
        LinkHub.note("IPTV · источник IGMP "+IptvAddress.text(local));
        LinkHub.note("IPTV · версия IGMP IGMPv2");
        LinkHub.note("IPTV · отправляется IGMPv2 Membership Report. Это не подтверждает приём подписки коммутатором.");
        join();
        run.stage(meter.report());
        run.iptvReport=meter.report();
    }
    private void feed(byte[] frame,int n,long now){
        byte[] ip=IptvSession.ipv4(frame,n);
        if(ip!=null){
            int kind=Igmp.type(ip,ip.length);
            String version=Igmp.version(kind);
            if(!version.isEmpty()){
                meter.igmp.add(version);
                if(kind==Igmp.QUERY)LinkHub.note("IPTV · получен IGMP Query · "+Igmp.queryVersion(ip,ip.length));
            }
            if(Igmp.asks(ip,ip.length,IptvAddress.parse(current.group)))join();
        }
        long before=meter.packets;
        int drops=meter.dropped;
        meter.frame(frame,n,now);
        if(meter.packets>0)run.iptvPlay.receiving();
        if(run.iptvPipe.encrypted())run.iptvPlay.encrypted();
        run.iptvPlay.table(run.iptvPipe.video(),run.iptvPipe.audio());
        run.iptvPlay.all(run.iptvPipe.allVideo(),run.iptvPipe.allAudio());
        if(meter.packets>before && before==0)LinkHub.note("IPTV · получен первый multicast-кадр");
        else if(meter.dropped>drops && meter.packets==0 && meter.dropNote.isEmpty()){
            meter.dropNote=meter.lastDrop;
            LinkHub.note("IPTV · UDP не выбранный поток · "+meter.lastDrop);
        }
        meter.tick(now,PhyWatch.down(run),false,run.iptvContinue);
        if(meter.reportDue(now))run.iptvReport=meter.report();
    }
    private void join(){
        byte[] group=IptvAddress.parse(current.group);
        send(group,Igmp.v2(local,group,false));
        if(!current.source.isEmpty()){
            byte[] source=IptvAddress.parse(current.source);
            if(source!=null)send(group,Igmp.v3(local,group,source));
        }
    }
    private void leave(){
        if(current==null)return;
        LinkHub.note("IPTV · отправка Leave");
        byte[] group=IptvAddress.parse(current.group);
        send(group,Igmp.v2(local,group,true));
    }
    private void stop(){
        leave();
        if(meter!=null){
            meter.tick(clock.getAsLong(),false,true,run.iptvContinue);
            run.iptvReport=meter.report();
        }
        run.iptvAttach=null;
        run.iptvLive=false;
        run.iptvWantFilter=false;
        run.iptvPipe.close();
        run.iptvPlay.stop();
    }
    private void send(byte[] group,byte[] ip){
        byte[] frame=new byte[Math.max(60,14+ip.length)];
        System.arraycopy(IptvAddress.mac(group),0,frame,0,6);
        System.arraycopy(mac,0,frame,6,6);
        Dhcp.put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        try{output.send(frame);}catch(RuntimeException ignored){}
    }
}
