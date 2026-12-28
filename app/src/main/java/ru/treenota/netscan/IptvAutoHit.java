package ru.treenota.netscan;

/** Confirmed or measured auto-discovery stream. */
final class IptvAutoHit {
    final String group,sourceIp,format,origin;
    volatile String name;
    final int port;
    final boolean mpeg,rtp;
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
    void note(byte[] payload,long now){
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
    boolean hasName(){
        String title=name;
        return !title.isEmpty() && !title.equals("-") && !title.equals(key());
    }
    String key(){return group+":"+port;}
    IptvScanHit scanHit(){
        return new IptvScanHit(group,port,mpeg,rtp,format,bps,packets,access,name);
    }
}
