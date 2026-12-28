package ru.treenota.netscan;

/** One scan result. MPEG-TS confirmation is separate from plain UDP. */
final class IptvScanHit {
    final String group,format,name;
    final int port,bps,packets;
    final boolean mpeg,rtp;
    final IptvServiceInfo.Access access;
    IptvScanHit(String group,int port,boolean mpeg,boolean rtp,String format,int bps,int packets){
        this(group,port,mpeg,rtp,format,bps,packets,IptvServiceInfo.Access.UNKNOWN,"");
    }
    IptvScanHit(String group,int port,boolean mpeg,boolean rtp,String format,int bps,int packets,
                IptvServiceInfo.Access access,String name){
        this.name=IptvServiceNames.clean(name);
        this.access=access;
        this.group=group;this.port=port;this.mpeg=mpeg;this.rtp=rtp;
        this.format=format;this.bps=bps;this.packets=packets;
    }
    String key(){return group+":"+port;}
    String title(IptvList book){
        IptvChannel saved=book==null?null:book.find(key());
        if(saved!=null && !saved.name.equals(key()))return saved.name;
        return name.isEmpty()?key():name;
    }
    IptvChannel channel(){
        return new IptvChannel(title(null),group,port,rtp?IptvChannel.Kind.RTP:IptvChannel.Kind.UDP,"","Найден поиском");
    }
}
