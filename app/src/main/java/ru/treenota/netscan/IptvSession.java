package ru.treenota.netscan;

import java.util.Arrays;

/** One multicast membership at a time on the existing Ethernet pipe. No DHCP and no VPN. */
final class IptvSession {
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final byte[] mac,local;
    private final java.util.function.LongSupplier clock;
    private IptvChannel current;
    IptvSession(EcmTrial.Input input,LanMarker.Output output,CableRun run,byte[] mac,byte[] local,
                java.util.function.LongSupplier clock){
        this.input=input;this.output=output;this.run=run;this.mac=mac;this.local=local;this.clock=clock;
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
        LinkHub.note("IPTV · конфигурация "+IptvAddress.text(local));
        LinkHub.note("IPTV · источник IGMP "+IptvAddress.text(local));
        LinkHub.note("IPTV · версия IGMP IGMPv2");
        LinkHub.note("IPTV · отправляется IGMPv2 Membership Report. Это не подтверждает приём подписки коммутатором.");
        if(!join(current))return "Не удалось отправить подписку IGMP.";
        run.stage(meter.report());
        PhyWatch phy=new PhyWatch(run.phy);
        try{
            while(!run.cancelled() && !LinkHub.haltIo){
                if(run.iptv!=null && !run.iptv.key().equals(current.key())){
                    leave(current);
                    current=run.iptv;
                    meter=new IptvMeter(current,clock.getAsLong());
                    if(!join(current))return "Не удалось переключить канал.";
                }
                long now=clock.getAsLong();
                phy.poll(run,now);
                boolean down=PhyWatch.down(run);
                run.waitLink=down;
                meter.tick(now,down,false,run.iptvContinue);
                int n=input.read(buffer,down?40:200);
                now=clock.getAsLong();
                if(n>0){
                    feed(meter,buffer,n,now);
                    meter.tick(now,down,false,run.iptvContinue);
                }
                if(meter.state==IptvMeter.State.TIMEOUT && !run.iptvContinue){
                    run.stage(meter.report()+"\nМожно продолжить ожидание.");
                    while(!run.cancelled() && !run.iptvContinue && !LinkHub.haltIo){
                        int extra=input.read(buffer,200);
                        if(extra>0){feed(meter,buffer,extra,clock.getAsLong());break;}
                    }
                    if(!run.iptvContinue && meter.firstNs==0)break;
                }
                run.stage(meter.report());
            }
        }finally{
            leave(current);
            meter.tick(clock.getAsLong(),false,true,run.iptvContinue);
            run.waitLink=false;
            run.stage(meter.report());
        }
        return meter.report();
    }
    private void feed(IptvMeter meter,byte[] frame,int n,long now){
        byte[] ip=ipv4(frame,n);
        if(ip==null){
            if(n>=14 && Dhcp.word(frame,12)==0x0800 && meter.packets==0 && meter.igmp.isEmpty())
                LinkHub.note("IPTV · кадр отброшен: неполный IPv4");
            return;
        }
        int kind=Igmp.type(ip,ip.length);
        String version=Igmp.version(kind);
        if(!version.isEmpty()){
            meter.igmp.add(version);
            if(kind==Igmp.QUERY)LinkHub.note("IPTV · получен IGMP Query · "+Igmp.queryVersion(ip,ip.length));
        }
        if(Igmp.asks(ip,ip.length,IptvAddress.parse(current.group)))join(current);
        long before=meter.packets;
        meter.packet(ip,ip.length,now);
        if(meter.packets>before && before==0)LinkHub.note("IPTV · получен первый multicast-кадр");
        else if(ip[9]==17 && before==meter.packets && meter.packets==0)LinkHub.note("IPTV · UDP-кадр отброшен: адрес или порт не совпали");
    }
    private boolean join(IptvChannel channel){
        byte[] group=IptvAddress.parse(channel.group);
        boolean ok=send(group,Igmp.v2(local,group,false));
        if(!channel.source.isEmpty()){
            byte[] source=IptvAddress.parse(channel.source);
            if(source!=null)send(group,Igmp.v3(local,group,source));
        }
        return ok;
    }
    private void leave(IptvChannel channel){
        if(channel==null)return;
        LinkHub.note("IPTV · отправка Leave");
        byte[] group=IptvAddress.parse(channel.group);
        send(group,Igmp.v2(local,group,true));
    }
    private boolean send(byte[] group,byte[] ip){
        byte[] frame=new byte[Math.max(60,14+ip.length)];
        System.arraycopy(IptvAddress.mac(group),0,frame,0,6);
        System.arraycopy(mac,0,frame,6,6);
        Dhcp.put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        try{return output.send(frame)==frame.length;}catch(RuntimeException e){return false;}
    }
    static byte[] ipv4(byte[] frame,int n){
        if(frame==null || n<34 || Dhcp.word(frame,12)!=0x0800)return null;
        int total=Dhcp.word(frame,16);
        if(total<20 || 14+total>n)return null;
        return Arrays.copyOfRange(frame,14,14+total);
    }
}
