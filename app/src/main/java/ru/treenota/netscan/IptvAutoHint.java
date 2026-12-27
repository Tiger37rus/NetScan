package ru.treenota.netscan;

/** Suspected multicast group. This is not a confirmed TV channel. */
final class IptvAutoHint {
    final String group,origin;
    final int port;
    final boolean confirmed;
    IptvAutoHint(String group,int port,String origin,boolean confirmed){
        this.group=group;this.port=port;this.origin=origin;this.confirmed=confirmed;
    }
    String key(){return group+":"+port;}
}
