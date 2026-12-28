package ru.treenota.netscan;

/** Scan on an already running Ethernet session. The session keeps the only USB reader. */
final class IptvScanAttach {
    private final CableRun run;
    private final IptvScanJob request;
    private final IptvMembership membership;
    private final byte[] local;
    private final java.util.function.LongSupplier clock;
    private String current;
    private IptvScan.Probe probe;
    private long untilNs;
    private int index;
    private IptvScanAttach(CableRun run,IptvScanJob request,LanMarker.Output output,byte[] mac,byte[] local,
                           java.util.function.LongSupplier clock){
        this.run=run;this.local=local;this.clock=clock;
        this.request=request;
        membership=new IptvMembership(run.igmpMode,output,mac,local);
    }
    static void pump(CableRun run,LanMarker.Output output,byte[] mac,byte[] local,
                     java.util.function.LongSupplier clock){
        if(run==null)return;
        IptvScanJob job=run.iptvScan;
        if(run.iptvScanAttach!=null && run.iptvScanAttach.request!=job)run.iptvScanAttach.stop();
        if(job==null || job.done){
            if(run.iptvScanAttach!=null)run.iptvScanAttach.stop();
            return;
        }
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0){
            job.status="Нет адреса IPv4. Произвольный адрес не подставлен.";
            return;
        }
        if(run.iptvScanAttach==null)run.iptvScanAttach=new IptvScanAttach(run,job,output,mac,local,clock);
        IptvScanAttach active=run.iptvScanAttach;
        active.tick();
        if(active.request==run.iptvScan){
            if(run.iptvScanAttach==active)run.iptvWantFilter=true;
            run.stage(active.request.report(System.currentTimeMillis()));
        }
    }
    static void frame(CableRun run,byte[] buffer,int n,long now){
        if(run==null || run.iptvScanAttach==null)return;
        run.iptvScanAttach.feed(buffer,n,now);
    }
    static void halt(CableRun run){
        if(run!=null && run.iptvScanAttach!=null)run.iptvScanAttach.stop();
        if(run!=null && run.iptvScan!=null && !run.iptvScan.done){
            run.iptvScan.cancelled=true;
            run.iptvScan.finish(System.currentTimeMillis(),LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен");
        }
        if(run!=null && run.iptv==null)run.iptvWantFilter=false;
    }
    private void tick(){
        IptvScanJob job=request;
        if(request.cancelled || request.done || run.cancelled() || LinkHub.haltIo){stop();return;}
        long now=clock.getAsLong();
        membership.tick(now);
        if(probe!=null && now<untilNs)return;
        if(probe!=null)finishProbe();
        if(index>=job.range.size()){
            job.checked=job.range.size();
            job.finish(System.currentTimeMillis(),"Поиск завершён");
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
        membership.query(ip,now);
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        if(udp==null)return;
        if(!IptvAddress.text(udp.dst).equals(current) || udp.dstPort!=probe.port)return;
        int ihl=(ip[0]&15)*4;
        byte[] payload=java.util.Arrays.copyOfRange(ip,ihl+8,Math.min(ip.length,ihl+8+udp.payload));
        probe.accept(payload,now);
    }
    private void finishProbe(){
        IptvScanHit hit=probe==null?null:probe.hit();
        if(hit!=null)request.add(hit);
        leave();
        probe=null;
        index++;
        request.checked=index;
    }
    private void stop(){
        if(probe!=null)finishProbe();
        leave();
        run.iptvScanAttach=null;
        if(run.iptv==null && run.iptvAuto==null)run.iptvWantFilter=false;
    }
    private void join(){membership.join(current,"",clock.getAsLong());}
    private void leave(){membership.leave();current=null;}
}
