package ru.treenota.netscan;

/** Announced IPTV service or playlist URL. Arbitrary HTTP links are not treated as playlists. */
final class IptvAutoService {
    final String name,group,url,origin;
    final int port;
    final boolean playlist;
    IptvAutoService(String name,String group,int port,String url,String origin,boolean playlist){
        this.name=name==null?"":name;
        this.group=group==null?"":group;
        this.port=port;
        this.url=url==null?"":url;
        this.origin=origin;
        this.playlist=playlist;
    }
}
