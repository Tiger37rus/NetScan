package ru.treenota.netscan;

/** Sequential multicast probe on the existing Ethernet pipe. One group at a time. */
final class IptvScanSession {
    private final EcmTrial.Input input;
    private final CableRun run;
    private final IptvMembership membership;
    private final byte[] local;
    private final java.util.function.LongSupplier clock;
    private String current;
    IptvScanSession(EcmTrial.Input input,LanMarker.Output output,CableRun run,byte[] mac,byte[] local,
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
        IptvScanJob job=run.iptvScan;
        if(job==null)return "Поиск не задан.";
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0)
            return "Нет адреса IPv4. Произвольный адрес не подставлен.";
        run.iptvWantFilter=true;
        LinkHub.note("IPTV · поиск каналов · "+job.range.start+"–"+job.range.end+":"+job.range.port);
        try{
            for(int i=0;i<job.range.size() && !stop();i++){
                current=job.range.address(i);
                job.current=current;
                job.status="Проверяется адрес";
                job.checked=i;
                run.stage(job.report(System.currentTimeMillis()));
                probe(job,buffer);
                job.checked=i+1;
            }
        }finally{
            leave();
            run.iptvWantFilter=false;
            if(stop() && job.checked<job.range.size()){
                job.cancelled=true;
                job.finish(System.currentTimeMillis(),LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен");
            }else job.finish(System.currentTimeMillis(),"Поиск завершён");
            run.stage(job.report(System.currentTimeMillis()));
        }
        return job.report(System.currentTimeMillis());
    }
    private void probe(IptvScanJob job,byte[] buffer){
        IptvScan.Probe probe=new IptvScan.Probe(current,job.range.port);
        if(!join(current)){
            job.status="Не удалось отправить подписку IGMP";
            return;
        }
        long until=clock.getAsLong()+job.range.waitMs*1_000_000L;
        try{
            while(!stop() && clock.getAsLong()<until){
                membership.tick(clock.getAsLong());
                int n=input.read(buffer,80);
                if(n>0)feed(probe,buffer,n,clock.getAsLong());
            }
        }finally{leave();}
        IptvScanHit hit=probe.hit();
        String group=probe.group;
        if(hit!=null)job.add(hit);
        else LinkHub.note("IPTV · "+group+":"+job.range.port+" · "+probe.miss());
    }
    private void feed(IptvScan.Probe probe,byte[] frame,int n,long now){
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
    private boolean join(String group){return membership.join(group,"",clock.getAsLong());}
    private void leave(){membership.leave();current=null;}
    private boolean stop(){return run.cancelled() || LinkHub.haltIo;}
}
