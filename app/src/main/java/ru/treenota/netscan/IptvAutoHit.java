package ru.treenota.netscan;

/** Confirmed or measured auto-discovery stream. */
final class IptvAutoHit {
    final String group,sourceIp,origin;
    volatile String name,format;
    final int port;
    volatile boolean mpeg,rtp;
    int bps,packets,bytes;
    long firstNs,lastNs;
    private final IptvServiceInfo service;
    private volatile IptvServiceInfo.Access access=IptvServiceInfo.Access.UNKNOWN;

    IptvAutoHit(IptvScanHit hit,String origin){
        group=hit.group;port=hit.port;sourceIp="";name=hit.name;
        format=hit.format;mpeg=hit.mpeg;rtp=hit.rtp;this.origin=origin;
        access=hit.access;bps=hit.bps;packets=hit.packets;
        service=null;
    }
    IptvAutoHit(String group,int port,String sourceIp,String format,boolean mpeg,boolean rtp,
                String origin,String name,byte[] payload,long now){
        this.group=group;this.port=port;this.sourceIp=sourceIp==null?"":sourceIp;
        this.format=format;this.mpeg=mpeg;this.rtp=rtp;this.origin=origin;
        this.name=IptvServiceNames.clean(name);
        service=new IptvServiceInfo();
        note(payload,now);
    }
    static IptvAutoHit candidate(IptvAutoHint hint){
        return new IptvAutoHit(hint.group,hint.port,"","Поток не подтверждён",false,false,
            hint.origin,"",new byte[0],0);
    }
    void note(byte[] payload,long now){
        if(payload!=null && IptvScan.mpegTs(payload)){
            mpeg=true;
            boolean packed=payload.length>=12 && (payload[0]&0xc0)==0x80 && payload.length>12 && (payload[12]&255)==0x47;
            if(packed)rtp=true;
            format=rtp?"RTP MPEG-TS":"MPEG-TS";
        }
        if(service!=null && mpeg){
            service.feed(payload);access=service.access();
            String live=service.name();
            if(!live.isEmpty())name=live;
        }
        packets++;
        bytes+=payload==null?0:payload.length;
        if(firstNs==0)firstNs=now;
        lastNs=now;
        if(firstNs>0 && lastNs>firstNs)bps=(int)(bytes*8_000_000_000L/(lastNs-firstNs));
    }
    void merge(IptvAutoHit next){
        if(next==null)return;
        if(next.mpeg && !mpeg){
            mpeg=true;
            rtp=next.rtp;
            format=next.format;
        }
        if(!hasName() && next.hasName())name=next.name;
        if(next.access()!=IptvServiceInfo.Access.UNKNOWN)access=next.access();
        if(next.bps>bps)bps=next.bps;
        if(next.packets>packets)packets=next.packets;
    }
    void confirm(IptvScanHit hit){
        if(hit==null)return;
        merge(new IptvAutoHit(hit,origin));
    }
    IptvServiceInfo.Access access(){return access;}
    boolean enough(){return mpeg && hasName();}
    boolean hasName(){
        String title=name;
        return !title.isEmpty() && !title.equals("-") && !title.equals(key());
    }
    String key(){return group+":"+port;}
    IptvScanHit scanHit(){
        return new IptvScanHit(group,port,mpeg,rtp,format,bps,packets,access,name);
    }
}
