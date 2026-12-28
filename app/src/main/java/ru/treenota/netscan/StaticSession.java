package ru.treenota.netscan;

import java.util.Arrays;

/** Static IPv4 on the same Ethernet path as DHCP. No DHCP messages are sent. */
final class StaticSession {
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final StaticProfile profile;
    private final byte[] mac;
    private final java.util.function.LongSupplier clock;
    private final byte[] pumpBuf=new byte[1600];
    private boolean firstOut,localSeen,gatewaySeen;
    private RoutePlan plan;
    private long lastStatsNs;
    StaticSession(EcmTrial.Input input,LanMarker.Output output,CableRun run,StaticProfile profile,byte[] mac,
                  java.util.function.LongSupplier clock){
        this.input=input;this.output=output;this.run=run;this.profile=profile;this.mac=mac;this.clock=clock;
    }
    String open(byte[] buffer){
        apply();
        run.mru=1500;
        plan=RoutePlan.ipv4(run.ipv4,LanPath.prefix(profile.mask),1500,dns1(),dns2(),!profile.hasGateway());
        LanPath path=new LanPath(mac,profile.local,profile.mask,profile.gateway,profile.dns1(),profile.dns2(),1500);
        run.speedPort=new SpeedPort(path,output);
        run.stage("Проверяем, свободен ли адрес");
        String conflict=probe(path,buffer);
        if(conflict!=null)return conflict;
        if(run.cancelled() || LinkHub.haltIo)return "Сеанс завершён.";
        run.stage(card(path));
        LinkHub.note("Статический IPv4 настроен · "+run.ipv4);
        if(run.onOnline!=null)run.onOnline.run();
        if(profile.hasGateway())send(path.arp(profile.gateway,false,null),path);
        PhyWatch phy=new PhyWatch(run.phy);
        boolean wasDown=false,opened=run.tunnel!=null;
        try{
            while(!run.cancelled() && !LinkHub.haltIo){
                long now=clock.getAsLong();
                phy.poll(run,now);
                boolean down=PhyWatch.down(run);
                run.waitLink=down;
                if(down){
                    wasDown=true;
                    run.recovering=false;
                    drain(path);
                    SpeedAttach.pump(run,now);
                    int n=input.read(buffer,40);
                    if(n>0)handle(path,buffer,n,now);
                    continue;
                }
                if(wasDown){
                    wasDown=false;
                    run.recovering=true;
                    path.clearArp();
                    if(profile.hasGateway())send(path.arp(profile.gateway,false,null),path);
                    LinkHub.note("Восстановление статического подключения. ARP очищен.");
                }
                if(!opened && run.onOnline!=null){opened=true;run.onOnline.run();}
                if(profile.hasGateway() && path.cached(profile.gateway,now)!=null){
                    gatewaySeen=true;
                    run.recovering=false;
                }else if(!profile.hasGateway())run.recovering=false;
                if(run.cancelled() || LinkHub.haltIo)break;
                pump(path,now);
                IptvAttach.pump(run,output,mac,profile.local,clock);
                IptvScanAttach.pump(run,output,mac,profile.local,clock);
                IptvAutoAttach.pump(run,output,mac,profile.local,clock);
                SpeedAttach.pump(run,now);
                int wait=run.speed!=null && !run.speed.done?4:run.tunnel!=null && run.tunnel.ready()?40:200;
                int n=SpeedAttach.read(run,input,buffer,wait);
                if(n<=0){maybeStats(path,now);continue;}
                handle(path,buffer,n,now);
                int got=1;
                int batchLimit=SpeedAttach.readBatch(run);
                while(got<batchLimit && !run.cancelled() && !LinkHub.haltIo){
                    n=SpeedAttach.read(run,input,buffer,1);
                    if(n<=0)break;
                    got++;
                    handle(path,buffer,n,clock.getAsLong());
                }
                maybeStats(path,clock.getAsLong());
            }
        }catch(RuntimeException e){
            return "Сеанс статического IP прерван при обмене по USB.";
        }finally{
            IptvAttach.halt(run);
            IptvScanAttach.halt(run);
            IptvAutoAttach.halt(run);
            SpeedAttach.halt(run);
            run.waitLink=false;run.recovering=false;
            run.stage(card(path)+"\n"+path.stats());
            LinkHub.note(path.stats());
        }
        return card(path)+"\n"+path.stats();
    }
    private String probe(LanPath path,byte[] buffer){
        GatewayFrames frames=new GatewayFrames(mac,profile.local,profile.hasGateway()?profile.gateway:profile.local);
        long start=clock.getAsLong();
        for(int i=0;i<3 && !run.cancelled();i++){
            if(!send(frames.probe(),path))return "Не удалось передать кадр по USB.";
            long until=clock.getAsLong()+400_000_000L;
            while(clock.getAsLong()<until && !run.cancelled()){
                int n=input.read(buffer,40);
                if(n<=0)continue;
                if(frames.receiveArp(buffer,n,false)==GatewayFrames.Arp.CONFLICT)
                    return "Обнаружен конфликт IP-адреса.";
            }
        }
        if(clock.getAsLong()==start)clock.getAsLong();
        return null;
    }
    private void handle(LanPath path,byte[] buffer,int n,long now){
        if(path.asksUs(buffer,n)){
            byte[] who=Arrays.copyOfRange(buffer,22,28);
            byte[] ip=Arrays.copyOfRange(buffer,28,32);
            send(path.arp(ip,true,who),path);
        }
        byte[] ip=path.unwrap(buffer,n,now);
        if(ip!=null){
            localSeen=true;
            if(path.ipv4In==1)LinkHub.note("Первый входящий IPv4");
            if(run.speedEngine!=null && SpeedAttach.take(run,ip,ip.length,clock.getAsLong())){
                // Measurement stays on USB and is not written to VPN/TUN.
            }else if(run.tunnel!=null && run.tunnel.ready() && !run.waitLink){run.tunnel.write(ip,ip.length);path.delivered();}
        }
        if(profile.hasGateway() && path.cached(profile.gateway,now)!=null)gatewaySeen=true;
        IptvAttach.frame(run,buffer,n,now);
        IptvScanAttach.frame(run,buffer,n,now);
        IptvAutoAttach.frame(run,buffer,n,now);
    }
    private void drain(LanPath path){
        if(run.tunnel==null || !run.tunnel.ready())return;
        for(int i=0;i<32;i++){
            int n=run.tunnel.read(pumpBuf);
            if(n<=0)break;
            path.tunIn++;
            path.dropLink++;
            path.drop("нет линка");
        }
    }
    private void pump(LanPath path,long now){
        if(run.tunnel==null || !run.tunnel.ready() || run.waitLink)return;
        for(int i=0;i<32;i++){
            if(run.cancelled() || LinkHub.haltIo)return;
            int n=run.tunnel.read(pumpBuf);
            if(n<=0)break;
            path.tunIn++;
            if(!plan.allows(pumpBuf,n)){path.drop("обход туннеля");continue;}
            byte[] frame=path.wrap(pumpBuf,n,now);
            if(frame==null && n>=20){
                byte[] hop=path.nextHop(java.util.Arrays.copyOfRange(pumpBuf,16,20));
                if(hop!=null && path.cached(hop,now)==null)send(path.arp(hop,false,null),path);
            }
            if(frame!=null && send(frame,path) && !firstOut){firstOut=true;LinkHub.note("Первый исходящий IPv4");}
        }
    }
    private void maybeStats(LanPath path,long now){
        if(lastStatsNs!=0 && now-lastStatsNs<15_000_000_000L)return;
        lastStatsNs=now;
        run.stage(card(path));
        LinkHub.note(path.stats());
    }
    private void apply(){
        run.ipv4=text(profile.local);
        run.mask=text(profile.mask);
        run.gateway=profile.hasGateway()?text(profile.gateway):"";
        run.dns=profile.dnsText();
        run.server="";
        run.leaseSec=0;
    }
    private String card(LanPath path){
        String gw=!profile.hasGateway()?"не задан":gatewaySeen?"доступен":"недоступен";
        String dns=run.dns==null || run.dns.isEmpty()?"не задан":"настроен";
        String local=localSeen?"подтверждён":"ещё не подтверждён";
        String inet=run.tunnel!=null && run.tunnel.ready()
            ?(profile.hasGateway()?"проверяется":"не проверялся"):"не включён";
        return "Статический IP · адрес назначен\nIP "+run.ipv4+"\nМаска "+run.mask
            +"\nШлюз "+(run.gateway.isEmpty()?"не задан":run.gateway)
            +"\nDNS "+(run.dns.isEmpty()?"не задан":run.dns)
            +"\nШлюз · "+gw+"\nDNS · "+dns
            +"\nЛокальный обмен · "+local
            +"\nИнтернет · "+inet
            +"\nVPN/TUN · "+(run.tunnel!=null && run.tunnel.ready()?"запущен":"не запущен");
    }
    private String dns1(){String[] p=run.dns.split(",",-1);return p.length>0?p[0]:"";}
    private String dns2(){String[] p=run.dns.split(",",-1);return p.length>1?p[1]:"";}
    private boolean send(byte[] frame,LanPath path){
        if(frame==null || run.cancelled() || LinkHub.haltIo || run.waitLink)return false;
        boolean ok=false;
        try{ok=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
        path.sent(ok);
        return ok;
    }
    private static String text(byte[] ip){
        return (ip[0]&255)+"."+(ip[1]&255)+"."+(ip[2]&255)+"."+(ip[3]&255);
    }
}
