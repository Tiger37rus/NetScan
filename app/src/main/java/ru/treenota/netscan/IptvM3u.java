package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** M3U import and export for udp://@ and rtp://@ multicast addresses only. */
final class IptvM3u {
    static String export(IptvList list){
        StringBuilder out=new StringBuilder("#EXTM3U\n");
        for(IptvChannel channel:list.channels){
            out.append("#EXTINF:-1,").append(channel.name.replace('\n',' ')).append('\n');
            out.append(channel.kind==IptvChannel.Kind.RTP?"rtp://@":"udp://@")
                .append(channel.group).append(':').append(channel.port).append('\n');
        }
        return out.toString();
    }
    static List<IptvChannel> parse(String text){
        List<IptvChannel> channels=new ArrayList<>();
        if(text==null)return channels;
        String pending="";
        for(String raw:text.split("\n")){
            String line=raw.trim();
            if(line.startsWith("#EXTINF")){
                int comma=line.indexOf(',');
                pending=comma>=0?line.substring(comma+1).trim():"";
            }else if(line.startsWith("udp://") || line.startsWith("rtp://")){
                IptvChannel channel=one(line,pending);
                if(channel!=null)channels.add(channel);
                pending="";
            }
        }
        return channels;
    }
    static IptvChannel parseAddress(String name,String address){
        if(address==null)return null;
        String line=address.trim();
        if(!line.startsWith("udp://") && !line.startsWith("rtp://"))return null;
        return one(line,name);
    }
    private static IptvChannel one(String line,String name){
        boolean rtp=line.startsWith("rtp://");
        String body=line.substring(line.indexOf("://")+3);
        if(body.startsWith("@"))body=body.substring(1);
        int colon=body.lastIndexOf(':');
        if(colon<=0)return null;
        String group=body.substring(0,colon);
        int port;
        try{port=Integer.parseInt(body.substring(colon+1).trim());}
        catch(NumberFormatException e){return null;}
        if(!IptvAddress.multicast(group) || !IptvAddress.port(port))return null;
        String title=name==null || name.isEmpty()?group+":"+port:name;
        return new IptvChannel(title,group,port,rtp?IptvChannel.Kind.RTP:IptvChannel.Kind.UDP,"","");
    }
}
