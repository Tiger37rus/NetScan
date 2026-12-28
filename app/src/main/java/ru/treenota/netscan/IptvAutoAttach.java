package ru.treenota.netscan;

/** Automatic discovery on an already running Ethernet session. */
final class IptvAutoAttach {
    private final CableRun run;
    private final IptvAutoJob request;
    private final IptvMembership membership;
    private final LanMarker.Output output;
    private final byte[] mac,local;
    private final java.util.function.LongSupplier clock;
    private final IptvDiscover discover=new IptvDiscover();
    private int phase;
    private IptvAutoNames names;
    private long untilNs;
    private int probeAt;
    private IptvScan.Probe probe;
    private IptvAutoAttach(CableRun run,IptvAutoJob request,LanMarker.Output output,byte[] mac,byte[] local,
                           java.util.function.LongSupplier clock){
        this.run=run;this.output=output;this.mac=mac;this.local=local;this.clock=clock;
        this.request=request;
        membership=new IptvMembership(run.igmpMode,output,mac,local);
    }
    static void pump(CableRun run,LanMarker.Output output,byte[] mac,byte[] local,
                     java.util.function.LongSupplier clock){
        if(run==null)return;
        IptvAutoJob job=run.iptvAuto;
        if(run.iptvAutoAttach!=null && run.iptvAutoAttach.request!=job)run.iptvAutoAttach.stop();
        if(job==null || job.done){
            if(run.iptvAutoAttach!=null)run.iptvAutoAttach.stop();
            return;
        }
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0){
            job.stage="Нет адреса IPv4. Произвольный адрес не подставлен.";
            return;
        }
        if(run.iptvAutoAttach==null)run.iptvAutoAttach=new IptvAutoAttach(run,job,output,mac,local,clock);
        IptvAutoAttach active=run.iptvAutoAttach;
        active.tick();
        if(active.request==run.iptvAuto){
            if(run.iptvAutoAttach==active)run.iptvWantFilter=true;
            run.stage(active.request.report(System.currentTimeMillis()));
        }
    }
    static void frame(CableRun run,byte[] buffer,int n,long now){
        if(run==null || run.iptvAutoAttach==null)return;
        run.iptvAutoAttach.feed(buffer,n,now);
    }
    static void halt(CableRun run){
        if(run!=null && run.iptvAutoAttach!=null)run.iptvAutoAttach.stop();
        if(run!=null && run.iptvAuto!=null && !run.iptvAuto.done){
            run.iptvAuto.cancelled=true;
            run.iptvAuto.finish(System.currentTimeMillis(),LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен");
        }
        if(run!=null && run.iptv==null && run.iptvScan==null)run.iptvWantFilter=false;
    }
    private void tick(){
        IptvAutoJob job=request;
        if(request.cancelled || request.done || run.cancelled() || LinkHub.haltIo){stop();return;}
        long now=clock.getAsLong();
        membership.tick(now);
        if(names!=null){
            if(names.remainingMs(now)==0)nextName(now);
            return;
        }
        if(untilNs==0)startPhase(0,now);
        if(now<untilNs)return;
        if(phase==0)startPhase(1,now);
        else if(phase==1)startPhase(2,now);
        else if(phase==2)startPhase(3,now);
        else if(phase==3)finishDiscovery(now);
        else if(phase==4)nextProbe(now);
    }
    private void startPhase(int next,long now){
        leave();
        phase=next;
        IptvAutoJob job=request;
        if(next==0){
            job.stage="Пассивное прослушивание";
            untilNs=now+IptvAutoSession.PASSIVE_MS*1_000_000L;
        }else if(next==1){
            job.stage="Объявления SAP/SDP";
            join(IptvDiscover.SAP_GROUP);
            untilNs=now+IptvAutoSession.DISCOVERY_MS*1_000_000L;
        }else if(next==2){
            job.stage="Объявления SSDP";
            join(IptvDiscover.SSDP_GROUP);
            sendUdp(IptvDiscover.SSDP_GROUP,IptvDiscover.SSDP_PORT,IptvAutoSession.ssdpQuery());
            untilNs=now+IptvAutoSession.DISCOVERY_MS*1_000_000L;
        }else{
            job.stage="Объявления mDNS";
            join(IptvDiscover.MDNS_GROUP);
            sendUdp(IptvDiscover.MDNS_GROUP,IptvDiscover.MDNS_PORT,IptvAutoSession.mdnsQuery());
            untilNs=now+IptvAutoSession.DISCOVERY_MS*1_000_000L;
        }
    }
    private void finishDiscovery(long now){
        leave();
        request.take(discover);
        IptvAutoSession.refreshPlan(request);
        if(request.planned.isEmpty()){
            request.ensureCandidates();
            nextName(now);
            return;
        }
        phase=4;
        probeAt=0;
        request.plannedCount=request.planned.size();
        request.stage="Быстрый поиск · "+request.plannedCount;
        startProbe(now);
    }
    private void nextProbe(long now){
        finishProbe();
        probeAt++;
        request.checked=probeAt;
        if(probeAt>=request.planned.size()){request.ensureCandidates();nextName(now);return;}
        startProbe(now);
    }
    private void startProbe(long now){
        IptvAutoHint hint=request.planned.get(probeAt);
        probe=new IptvScan.Probe(hint.group,hint.port);
        join(hint.group);
        untilNs=now+IptvAutoSession.PROBE_MS*1_000_000L;
    }
    private void finishProbe(){
        if(probe==null)return;
        IptvScanHit hit=probe.hit();
        IptvAutoHint hint=request.planned.get(Math.min(probeAt,request.planned.size()-1));
        if(hit!=null && hit.mpeg)
            request.addStream(new IptvAutoHit(hit,"проверка известного адреса · "+hint.origin));
        leave();
        probe=null;
        request.take(discover);
    }
    private void nextName(long now){
        leave();
        if(names==null)names=new IptvAutoNames(request);
        IptvAutoHit target=names.next(now);
        if(target==null){complete();return;}
        join(target.group);
    }
    private void feed(byte[] buffer,int n,long now){
        observeQuery(buffer,n,now);
        if(names!=null){
            names.frame(buffer,n,now);
            return;
        }
        discover.frame(buffer,n,now);
        request.take(discover);
        if(probe==null)return;
        byte[] ip=IptvParse.ipv4(buffer,n);
        if(ip==null)return;
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        if(udp==null)return;
        if(!IptvAddress.text(udp.dst).equals(probe.group) || udp.dstPort!=probe.port)return;
        int ihl=(ip[0]&15)*4;
        byte[] payload=java.util.Arrays.copyOfRange(ip,ihl+8,Math.min(ip.length,ihl+8+udp.payload));
        probe.accept(payload,now);
    }
    private void complete(){
        leave();
        request.take(discover);
        request.ensureCandidates();
        request.finish(System.currentTimeMillis(),request.streams().isEmpty()?IptvDiscover.empty():"Поиск завершён");
        run.iptvAutoAttach=null;
        if(run.iptv==null && run.iptvScan==null)run.iptvWantFilter=false;
    }
    private void stop(){
        if(phase==4)finishProbe();
        leave();
        run.iptvAutoAttach=null;
        if(run.iptv==null && run.iptvScan==null)run.iptvWantFilter=false;
    }
    private void observeQuery(byte[] b,int n,long now){
        if(n>=34 && b[23]==2)membership.query(IptvParse.ipv4(b,n),now);
    }
    private void join(String group){
        membership.join(group,"",clock.getAsLong());
    }
    private void leave(){membership.leave();}
    private void sendUdp(String group,int port,byte[] payload){
        byte[] dest=IptvAddress.parse(group);
        byte[] ip=new byte[28+payload.length];
        ip[0]=0x45;Dhcp.put(ip,2,ip.length);ip[8]=1;ip[9]=17;
        System.arraycopy(local,0,ip,12,4);System.arraycopy(dest,0,ip,16,4);
        Dhcp.put(ip,20,1900);Dhcp.put(ip,22,port);Dhcp.put(ip,24,8+payload.length);
        System.arraycopy(payload,0,ip,28,payload.length);
        Dhcp.put(ip,10,~Dhcp.sum(ip,0,20,0));
        send(dest,ip);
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
