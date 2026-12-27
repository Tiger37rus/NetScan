package ru.treenota.netscan;

/** Scan on an already running Ethernet session. The session keeps the only USB reader. */
final class IptvScanAttach {
    private final CableRun run;
    private final LanMarker.Output output;
    private final byte[] mac,local;
    private final java.util.function.LongSupplier clock;
    private String current;
    private IptvScan.Probe probe;
    private long untilNs;
    private int index;
    private IptvScanAttach(CableRun run,LanMarker.Output output,byte[] mac,byte[] local,
                           java.util.function.LongSupplier clock){
        this.run=run;this.output=output;this.mac=mac;this.local=local;this.clock=clock;
    }
    static void pump(CableRun run,LanMarker.Output output,byte[] mac,byte[] local,
                     java.util.function.LongSupplier clock){
        if(run==null)return;
        if(run.iptvScan==null || run.iptvScan.done){
            if(run.iptvScanAttach!=null)run.iptvScanAttach.stop();
            return;
        }
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0){
            run.iptvScan.status="Нет адреса IPv4. Произвольный адрес не подставлен.";
            return;
        }
        if(run.iptvScanAttach==null)run.iptvScanAttach=new IptvScanAttach(run,output,mac,local,clock);
        run.iptvScanAttach.tick();
        run.iptvWantFilter=true;
        run.stage(run.iptvScan.report(System.currentTimeMillis()));
    }
    static void frame(CableRun run,byte[] buffer,int n,long now){
        if(run==null || run.iptvScanAttach==null)return;
        run.iptvScanAttach.feed(buffer,n,now);
    }
    static void halt(CableRun run){
        if(run!=null && run.iptvScanAttach!=null)run.iptvScanAttach.stop();
        if(run!=null && run.iptvScan!=null && !run.iptvScan.done){
            run.iptvScan.running=false;
            run.iptvScan.done=true;
            run.iptvScan.cancelled=true;
            run.iptvScan.status=LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен";
        }
        if(run!=null && run.iptv==null)run.iptvWantFilter=false;
    }
    private void tick(){
        IptvScanJob job=run.iptvScan;
        if(run.cancelled() || LinkHub.haltIo){stop();return;}
        long now=clock.getAsLong();
        if(probe!=null && now<untilNs)return;
        if(probe!=null)finishProbe();
        if(index>=job.range.size()){
            job.checked=job.range.size();
            job.running=false;
            job.done=true;
            job.status="Поиск завершён";
            stop();
            return;
        }
        current=job.range.address(index);
        job.current=current;
        job.checked=index;
        job.status="Проверяется адрес";
        probe=new IptvScan.Probe(current,job.range.port);
        untilNs=now+job.range.waitMs*1_000_000L;
        join();
    }
    private void feed(byte[] frame,int n,long now){
        if(probe==null || current==null)return;
        byte[] ip=IptvParse.ipv4(frame,n);
        if(ip==null)return;
        if(Igmp.asks(ip,ip.length,IptvAddress.parse(current)))join();
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        if(udp==null)return;
        if(!IptvAddress.text(udp.dst).equals(current) || udp.dstPort!=probe.port)return;
        int ihl=(ip[0]&15)*4;
        byte[] payload=java.util.Arrays.copyOfRange(ip,ihl+8,Math.min(ip.length,ihl+8+udp.payload));
        probe.accept(payload,now);
    }
    private void finishProbe(){
        IptvScanHit hit=probe==null?null:probe.hit();
        if(hit!=null)run.iptvScan.add(hit);
        leave();
        probe=null;
        index++;
        run.iptvScan.checked=index;
    }
    private void stop(){
        if(probe!=null)finishProbe();
        leave();
        run.iptvScanAttach=null;
        if(run.iptv==null)run.iptvWantFilter=false;
    }
    private void join(){
        if(current==null)return;
        send(IptvAddress.parse(current),Igmp.v2(local,IptvAddress.parse(current),false));
    }
    private void leave(){
        if(current==null)return;
        send(IptvAddress.parse(current),Igmp.v2(local,IptvAddress.parse(current),true));
        current=null;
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
