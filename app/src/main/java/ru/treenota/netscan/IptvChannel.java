package ru.treenota.netscan;

/** One local multicast stream. Source is optional and is not invented. */
final class IptvChannel {
    enum Kind { UDP, RTP }
    final String name,group,source,comment;
    final int port;
    final Kind kind;
    IptvChannel(String name,String group,int port,Kind kind,String source,String comment){
        this.name=clean(name,64);
        this.group=group==null?"":group.trim();
        this.port=port;
        this.kind=kind==null?Kind.UDP:kind;
        this.source=source==null?"":source.trim();
        this.comment=clean(comment,160);
        if(this.name.isEmpty())throw new IllegalArgumentException("Укажите название канала");
        if(!IptvAddress.multicast(this.group))throw new IllegalArgumentException("Нужен multicast-адрес IPv4");
        if(!IptvAddress.port(port))throw new IllegalArgumentException("Порт от 1 до 65535");
        if(!this.source.isEmpty() && IptvAddress.parse(this.source)==null)
            throw new IllegalArgumentException("Проверьте адрес источника");
    }
    String key(){return group+":"+port;}
    private static String clean(String value,int max){
        String text=value==null?"":value.trim().replace('\n',' ');
        return text.length()>max?text.substring(0,max):text;
    }
}
