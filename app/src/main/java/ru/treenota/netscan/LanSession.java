package ru.treenota.netscan;

import java.util.Arrays;

/** DHCP lease plus Ethernet forwarding. USB is only the frame pipe. */
final class LanSession {
    static final String REBIND="Нужна новая аренда DHCP.";
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final java.util.function.LongSupplier clock;
    private final byte[] pumpBuf=new byte[1600];
    private boolean firstOut;
    private RoutePlan plan;
    private long lastStatsNs;
    private byte[] pendingRenew;
    private Dhcp.Reply pendingAck;
    private String renewStop;
    LanSession(EcmTrial.Input input,LanMarker.Output output,CableRun run,java.util.function.LongSupplier clock){
        this.input=input;this.output=output;this.run=run;this.clock=clock;
    }
    String open(byte[] buffer,byte[] request,Dhcp.Reply ack,byte[] client,long start){
        if(ack.router==null || ack.mask==null)return "Для интернета нужны маска и шлюз.";
        byte[] dns1=ack.dns==null?new byte[4]:LanPath.parse(ack.dns.split(",")[0]);
        byte[] dns2=ack.dns!=null && ack.dns.contains(",")?LanPath.parse(ack.dns.split(",")[1]):new byte[4];
        int mtu=1500;
        try{if(ack.mtu!=null)mtu=Integer.parseInt(ack.mtu);}catch(RuntimeException ignored){}
        LanPath path=new LanPath(client,ack.address,ack.mask,ack.router,dns1,dns2,mtu);
        apply(ack);
        run.mru=path.mtu;
        run.speedPort=new SpeedPort(path,output);
        plan=RoutePlan.dhcp(run.ipv4,path.prefix,path.mtu,run.dns,"");
        run.stage("Начало передачи DHCP");
        boolean release=true,firstIn=false;
        firstOut=false;
        int renewals=0;
        long lifetime=life(ack),t2=bound(ack,lifetime),t1=renewAt(ack,lifetime,t2);
        long next=t1,arpAt=0,probeAt=0;
        int step=0;
        byte[] pending=null;
        boolean broadcast=false,opened=false,wasDown=false;
        String probes="";
        PhyWatch phy=new PhyWatch(run.phy);
        try{
            send(path.arp(ack.router,false,null),path);
            while(!run.cancelled()){
                long now=clock.getAsLong();
                phy.poll(run,now);
                boolean down=PhyWatch.down(run);
                run.waitLink=down;
                if(down){
                    wasDown=true;
                    run.recovering=false;
                    drain(path);
                    long elapsed=(now-start)/1000000L;
                    if(elapsed>=lifetime){release=false;probes="Срок аренды истёк.";break;}
                    if(run.cancelled() || LinkHub.haltIo)break;
                    SpeedAttach.pump(run,now);
                    int n=input.read(buffer,40);
                    if(n>0)handle(path,buffer,n,now,step,firstIn);
                    continue;
                }
                if(wasDown){
                    wasDown=false;
                    run.recovering=true;
                    path.clearArp();
                    send(path.arp(ack.router,false,null),path);
                    arpAt=now+2_000_000_000L;
                    if((now-start)/1000000L>=t1)next=0;
                    LinkHub.note("Восстановление подключения. ARP очищен.");
                }
                long elapsed=(now-start)/1000000L;
                if(elapsed>=lifetime){release=false;probes="Срок аренды истёк.";break;}
                if(elapsed>=next){
                    boolean rebind=elapsed>=t2;
                    if(pending==null || rebind!=broadcast){broadcast=rebind;pending=Dhcp.renew(request,ack,broadcast);pendingRenew=pending;pendingAck=ack;}
                    if(!send(pending,path)){probes="Не удалось отправить продление.";break;}
                    next=Math.min(broadcast?lifetime:t2,elapsed+Math.max(60000,(broadcast?lifetime:t2)-elapsed)/2);
                }
                if(now>=arpAt && path.cached(ack.router,now)==null){
                    send(path.arp(ack.router,false,null),path);arpAt=now+2_000_000_000L;
                }
                if(path.cached(ack.router,now)!=null && !opened && run.onOnline!=null){
                    opened=true;run.onOnline.run();
                }
                if(path.cached(ack.router,now)!=null)run.recovering=false;
                if(now>=probeAt && step<4 && path.cached(ack.router,now)!=null){
                    probeAt=now+1_000_000_000L;
                    probes=probe(path,step,now);
                    step++;
                    run.stage(card(renewals)+"\n"+probes+"\n"+path.stats());
                }
                if(run.cancelled() || LinkHub.haltIo)break;
                pump(path,now);
                IptvAttach.pump(run,output,client,ack.address,clock);
                IptvScanAttach.pump(run,output,client,ack.address,clock);
                IptvAutoAttach.pump(run,output,client,ack.address,clock);
                SpeedAttach.pump(run,now);
                if(run.cancelled() || LinkHub.haltIo)break;
                int wait=run.speed!=null && !run.speed.done?4:run.tunnel!=null && run.tunnel.ready()?40:200;
                int n=SpeedAttach.read(run,input,buffer,wait);
                if(n<=0){maybeStats(path,now);continue;}
                int got=1;
                path.queue(got);
                String stop=handle(path,buffer,n,now,step,firstIn);
                if(stop!=null){
                    if(REBIND.equals(stop)){release=false;return REBIND;}
                    probes=stop;if(stop.contains("NAK") || stop.contains("истёк"))release=false;break;
                }
                firstIn=firstIn || path.ipv4In>0;
                int batchLimit=SpeedAttach.readBatch(run);
                while(got<batchLimit && !run.cancelled() && !LinkHub.haltIo){
                    n=SpeedAttach.read(run,input,buffer,1);
                    if(n<=0)break;
                    got++;
                    path.queue(got);
                    stop=handle(path,buffer,n,clock.getAsLong(),step,true);
                    if(stop!=null){
                        if(REBIND.equals(stop)){release=false;return REBIND;}
                        probes=stop;if(stop.contains("NAK"))release=false;break;
                    }
                }
                if(renewStop!=null){
                    if(REBIND.equals(renewStop)){release=false;return REBIND;}
                    probes=renewStop;release=false;break;
                }
                if(pending!=null && pendingRenew==null && pendingAck!=null && pendingAck.type==5){
                    Dhcp.Reply reply=pendingAck;
                    if(!Arrays.equals(ack.address,reply.address) || changed(ack,reply)){
                        apply(reply);
                        path=rebuild(client,reply);
                        run.speedPort=new SpeedPort(path,output);
                        plan=RoutePlan.dhcp(run.ipv4,path.prefix,path.mtu,run.dns,"");
                        path.clearArp();
                        if(run.onOnline!=null)run.onOnline.run();
                        LinkHub.note("Параметры DHCP изменились. Подключение обновлено.");
                    }
                    request=pending;ack=reply;start=clock.getAsLong();renewals++;pending=null;pendingAck=null;
                    lifetime=life(ack);t2=bound(ack,lifetime);t1=renewAt(ack,lifetime,t2);
                    next=ack.t1>0?ack.t1*1000L:lifetime/2;
                }
                maybeStats(path,clock.getAsLong());
            }
        }catch(RuntimeException e){
            probes="Сеанс DHCP прерван при обмене по USB.";
        }finally{
            IptvAttach.halt(run);
            IptvScanAttach.halt(run);
            IptvAutoAttach.halt(run);
            SpeedAttach.halt(run);
            run.waitLink=false;run.recovering=false;
            if(release && !LinkHub.haltIo)release(Dhcp.message(request,ack,true),path);
            else if(release)LinkHub.note("DHCPRELEASE пропущен при остановке.");
            run.stage(card(renewals)+"\n"+probes+"\n"+path.stats());
            LinkHub.note(path.stats());
        }
        return card(renewals)+"\n"+probes+"\n"+path.stats();
    }
    private String handle(LanPath path,byte[] buffer,int n,long now,int step,boolean firstIn){
        long began=System.nanoTime();
        if(path.asksUs(buffer,n)){
            byte[] who=Arrays.copyOfRange(buffer,22,28);
            byte[] ip=Arrays.copyOfRange(buffer,28,32);
            send(path.arp(ip,true,who),path);
        }
        byte[] ip=path.unwrap(buffer,n,now);
        if(ip!=null){
            if(!firstIn && path.ipv4In==1)LinkHub.note("Первый входящий IPv4");
            if(run.speedEngine!=null && SpeedAttach.take(run,ip,ip.length,clock.getAsLong())){
                // Measurement stays on USB and is not written to VPN/TUN.
            }else if(run.tunnel!=null && run.tunnel.ready() && !run.waitLink){run.tunnel.write(ip,ip.length);path.delivered();}
        }
        IptvAttach.frame(run,buffer,n,now);
        IptvScanAttach.frame(run,buffer,n,now);
        IptvAutoAttach.frame(run,buffer,n,now);
        if(pendingRenew!=null){
            Dhcp.Reply reply=Dhcp.parse(buffer,n,pendingRenew);
            if(reply!=null && reply.direct && reply.type==6)renewStop=run.recovering?REBIND:"Продление отклонено (DHCPNAK).";
            if(reply!=null && reply.direct && reply.type==5){
                pendingAck=reply;pendingRenew=null;
            }
        }
        path.handled(System.nanoTime()-began);
        return renewStop;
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
            path.queue(i+1);
            if(!plan.allows(pumpBuf,n)){path.drop("обход туннеля");continue;}
            byte[] frame=path.wrap(pumpBuf,n,now);
            if(frame!=null){
                if(send(frame,path) && !firstOut){firstOut=true;LinkHub.note("Первый исходящий IPv4");}
            }
        }
    }
    private void maybeStats(LanPath path,long now){
        if(lastStatsNs!=0 && now-lastStatsNs<15_000_000_000L)return;
        lastStatsNs=now;
        LinkHub.note(path.stats());
    }
    private void apply(Dhcp.Reply ack){
        run.ipv4=Dhcp.ip(ack.address,0);
        run.mask=Dhcp.ip(ack.mask,0);
        run.gateway=Dhcp.ip(ack.router,0);
        run.server=ack.server==null?"":Dhcp.ip(ack.server,0);
        run.dns=ack.dns==null?"":ack.dns;
        run.leaseSec=ack.duration==0xffffffffL?0:ack.duration;
    }
    private LanPath rebuild(byte[] client,Dhcp.Reply ack){
        byte[] dns1=ack.dns==null?new byte[4]:LanPath.parse(ack.dns.split(",")[0]);
        byte[] dns2=ack.dns!=null && ack.dns.contains(",")?LanPath.parse(ack.dns.split(",")[1]):new byte[4];
        int mtu=1500;
        try{if(ack.mtu!=null)mtu=Integer.parseInt(ack.mtu);}catch(RuntimeException ignored){}
        return new LanPath(client,ack.address,ack.mask,ack.router,dns1,dns2,mtu);
    }
    private boolean changed(Dhcp.Reply old,Dhcp.Reply next){
        return next.mask!=null && !Arrays.equals(old.mask,next.mask)
            || next.router!=null && !Arrays.equals(old.router,next.router)
            || next.dns!=null && old.dns!=null && !old.dns.equals(next.dns);
    }
    private long life(Dhcp.Reply ack){return ack.duration==0xffffffffL?Long.MAX_VALUE:ack.duration*1000L;}
    private long bound(Dhcp.Reply ack,long lifetime){
        return ack.t2>0 && ack.t2<ack.duration?ack.t2*1000L:lifetime/8*7;
    }
    private long renewAt(Dhcp.Reply ack,long lifetime,long t2){
        return ack.t1>0 && ack.t1*1000L<t2?ack.t1*1000L:Math.min(lifetime/2,t2/2);
    }
    private String card(int renewals){
        return "DHCP · адрес получен\nIP "+run.ipv4+"\nМаска "+run.mask+"\nШлюз "+run.gateway
            +"\nDNS "+run.dns+"\nСервер "+run.server
            +"\nАренда "+(run.leaseSec==0?"без срока":run.leaseSec+" с")+"\nПродлений "+renewals;
    }
    private String probeName(int step){
        return step==0?"шлюза":step==1?"1.1.1.1":step==2?"8.8.8.8":"DNS";
    }
    private String probe(LanPath path,int step,long now){
        byte[] dest=step==0?path.gateway:step==1?new byte[]{1,1,1,1}:step==2?new byte[]{8,8,8,8}:path.dns1;
        String name=probeName(step);
        if(step==3 && (dest[0]==0))return "DNS · сервер не получен";
        byte[] ip=step==3?path.dns(dest,0x4e53):path.echo(dest,0x4e53,step+1);
        byte[] frame=path.wrap(ip,ip.length,now);
        if(frame==null)return name+" · нет MAC, запрос не отправлен";
        return send(frame,path)?name+" · запрос передан в USB":name+" · ошибка USB";
    }
    private boolean send(byte[] frame,LanPath path){
        if(frame==null || run.cancelled() || LinkHub.haltIo || run.waitLink)return false;
        boolean ok=false;
        try{ok=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
        path.sent(ok);
        if(!ok && path.usbFail==1)LinkHub.note("DHCP-сеть · первая ошибка передачи · "+path.stats());
        return ok;
    }
    private boolean release(byte[] frame,LanPath path){
        if(frame==null || LinkHub.haltIo)return false;
        boolean ok=false;
        try{ok=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
        path.sent(ok);
        return ok;
    }
}
