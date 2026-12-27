package ru.treenota.netscan;

/** One scan result. MPEG-TS confirmation is separate from plain UDP. */
final class IptvScanHit {
    final String group,format;
    final int port,bps,packets;
    final boolean mpeg,rtp;
    IptvScanHit(String group,int port,boolean mpeg,boolean rtp,String format,int bps,int packets){
        this.group=group;this.port=port;this.mpeg=mpeg;this.rtp=rtp;
        this.format=format;this.bps=bps;this.packets=packets;
    }
    String key(){return group+":"+port;}
    IptvChannel channel(){
        return new IptvChannel(group+":"+port,group,port,rtp?IptvChannel.Kind.RTP:IptvChannel.Kind.UDP,"","Найден поиском");
    }
}
