package ru.treenota.netscan;

/** Isolated automatic IPTV discovery on the existing Ethernet pipe. */
final class IptvAutoSession {
    static final int PASSIVE_MS=6000;
    static final int DISCOVERY_MS=1500;
    static final int PROBE_MS=200;
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final IptvMembership membership;
    private final byte[] mac,local;
    private final java.util.function.LongSupplier clock;
    IptvAutoSession(EcmTrial.Input input,LanMarker.Output output,CableRun run,byte[] mac,byte[] local,
                    java.util.function.LongSupplier clock){
        this.input=input;this.output=output;this.run=run;this.mac=mac;this.local=local;this.clock=clock;
        membership=new IptvMembership(run.igmpMode,output,mac,local);
    }
    EcmTrial.Input input(){
        return new EcmTrial.Input(){
            String result;
            public int read(byte[] b,int timeout){result=open(b);return 0;}
            public String summary(){return result;}
        };
    }
    String open(byte[] buffer){
        IptvAutoJob job=run.iptvAuto;
        if(job==null)return "Поиск не задан.";
        if(local==null || (local[0]|local[1]|local[2]|local[3])==0)
            return "Нет адреса IPv4. Произвольный адрес не подставлен.";
        IptvDiscover discover=new IptvDiscover();
        run.iptvWantFilter=true;
        LinkHub.note("IPTV · автоматический поиск");
        try{
            job.stage="Пассивное прослушивание";
            listen(job,discover,buffer,PASSIVE_MS);
            job.stage="Объявления SAP/SDP";
            discoverGroup(job,discover,buffer,IptvDiscover.SAP_GROUP,IptvDiscover.SAP_PORT,null);
            job.stage="Объявления SSDP";
            discoverGroup(job,discover,buffer,IptvDiscover.SSDP_GROUP,IptvDiscover.SSDP_PORT,ssdpQuery());
            job.stage="Объявления mDNS";
            discoverGroup(job,discover,buffer,IptvDiscover.MDNS_GROUP,IptvDiscover.MDNS_PORT,mdnsQuery());
            job.take(discover);
            refreshPlan(job);
            if(!stop()){
                java.util.List<IptvAutoHint> plan=job.planned;
                job.plannedCount=plan.size();
                job.stage=plan.isEmpty()
                    ?"Известных адресов для проверки нет"
                    :"Быстрый поиск · "+plan.size();
                run.stage(job.report(System.currentTimeMillis()));
                for(int i=0;i<plan.size() && !stop();i++){
                    job.checked=i;
                    probe(job,discover,buffer,plan.get(i));
                    job.checked=i+1;
                    job.take(discover);
                }
            }
            job.ensureCandidates();
            if(!stop())resolveNames(job,buffer);
        }finally{
            leave();
            run.iptvWantFilter=false;
            job.take(discover);
            if(stop()){
                job.cancelled=true;
                job.finish(System.currentTimeMillis(),LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен");
            }else job.finish(System.currentTimeMillis(),job.streams().isEmpty()?IptvDiscover.empty():"Поиск завершён");
            run.stage(job.report(System.currentTimeMillis()));
        }
        return job.report(System.currentTimeMillis());
    }
    private void listen(IptvAutoJob job,IptvDiscover discover,byte[] buffer,int ms){
        long until=clock.getAsLong()+ms*1_000_000L;
        while(!stop() && clock.getAsLong()<until){
            membership.tick(clock.getAsLong());
            int n=input.read(buffer,80);
            if(n>0){
                long now=clock.getAsLong();
                observeQuery(buffer,n,now);
                discover.frame(buffer,n,now);
            }
            job.take(discover);
            run.stage(job.report(System.currentTimeMillis()));
        }
    }
    private void discoverGroup(IptvAutoJob job,IptvDiscover discover,byte[] buffer,String group,int port,byte[] query){
        if(stop())return;
        join(group);
        if(query!=null)sendUdp(group,port,query);
        listen(job,discover,buffer,DISCOVERY_MS);
        leave();
    }
    private void probe(IptvAutoJob job,IptvDiscover discover,byte[] buffer,IptvAutoHint hint){
        IptvScan.Probe probe=new IptvScan.Probe(hint.group,hint.port);
        join(hint.group);
        long until=clock.getAsLong()+PROBE_MS*1_000_000L;
        try{
            while(!stop() && clock.getAsLong()<until){
                membership.tick(clock.getAsLong());
                int wait=(int)Math.max(1,(until-clock.getAsLong()+999_999L)/1_000_000L);
                int n=input.read(buffer,Math.min(wait,80));
                if(n<=0)continue;
                observeQuery(buffer,n,clock.getAsLong());
                discover.frame(buffer,n,clock.getAsLong());
                byte[] ip=IptvParse.ipv4(buffer,n);
                if(ip==null)continue;
                IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
                if(udp==null)continue;
                if(!IptvAddress.text(udp.dst).equals(hint.group) || udp.dstPort!=hint.port)continue;
                int ihl=(ip[0]&15)*4;
                byte[] payload=java.util.Arrays.copyOfRange(ip,ihl+8,Math.min(ip.length,ihl+8+udp.payload));
                probe.accept(payload,clock.getAsLong());
            }
        }finally{leave();}
        IptvScanHit hit=probe.hit();
        if(hit!=null && hit.mpeg)
            job.addStream(new IptvAutoHit(hit,"проверка известного адреса · "+hint.origin));
        else if(hit==null)LinkHub.note("IPTV · "+hint.group+":"+hint.port+" · "+probe.miss());
    }
    private void resolveNames(IptvAutoJob job,byte[] buffer){
        IptvAutoNames names=new IptvAutoNames(job);
        while(!stop()){
            IptvAutoHit target=names.next(clock.getAsLong());
            if(target==null)return;
            run.stage(job.report(System.currentTimeMillis()));
            if(!membership.join(target.group,"",clock.getAsLong()))continue;
            try{
                while(!stop()){
                    long now=clock.getAsLong();
                    int left=names.remainingMs(now);
                    if(left==0)break;
                    membership.tick(now);
                    int n=input.read(buffer,Math.min(left,80));
                    if(n<=0 || stop())continue;
                    now=clock.getAsLong();
                    observeQuery(buffer,n,now);
                    names.frame(buffer,n,now);
                }
            }finally{leave();}
        }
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
    private boolean send(byte[] group,byte[] ip){
        byte[] frame=new byte[Math.max(60,14+ip.length)];
        System.arraycopy(IptvAddress.mac(group),0,frame,0,6);
        System.arraycopy(mac,0,frame,6,6);
        Dhcp.put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        try{return output.send(frame)==frame.length;}catch(RuntimeException e){return false;}
    }
    static void refreshPlan(IptvAutoJob job){
        if(job==null)return;
        java.util.List<IptvAutoHint> extra=new java.util.ArrayList<>(job.planned);
        extra.addAll(IptvAutoPlan.candidates(null,"",job));
        job.planned.clear();
        job.planned.addAll(IptvDiscover.limit(extra));
    }
    private boolean stop(){return run.cancelled() || LinkHub.haltIo;}
    static byte[] ssdpQuery(){
        return ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: ssdp:all\r\n\r\n")
            .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }
    static byte[] mdnsQuery(){
        byte[] name=new byte[]{9,'_','s','e','r','v','i','c','e','s',7,'_','d','n','s','-','s','d',4,'_','u','d','p',5,'l','o','c','a','l',0};
        byte[] packet=new byte[12+name.length+4];
        packet[5]=1;
        System.arraycopy(name,0,packet,12,name.length);
        packet[12+name.length]=0;packet[13+name.length]=12;
        packet[14+name.length]=0;packet[15+name.length]=1;
        return packet;
    }
}
