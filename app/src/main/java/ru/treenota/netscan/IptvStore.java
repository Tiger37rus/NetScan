package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Offline local playlists. Nothing is uploaded. */
final class IptvStore {
    static String encode(List<IptvList> lists){
        StringBuilder out=new StringBuilder("iptv ").append(IptvList.SCHEMA).append('\n');
        for(IptvList list:lists){
            out.append("LIST\t").append(esc(list.id)).append('\t').append(esc(list.name)).append('\t')
                .append(esc(list.operator)).append('\t').append(esc(list.country)).append('\t')
                .append(esc(list.region)).append('\t').append(esc(list.city)).append('\t')
                .append(esc(list.comment)).append('\n');
            for(IptvChannel channel:list.channels){
                out.append("CH\t").append(esc(channel.name)).append('\t').append(esc(channel.group)).append('\t')
                    .append(channel.port).append('\t').append(channel.kind.name()).append('\t')
                    .append(esc(channel.source)).append('\t').append(esc(channel.comment)).append('\n');
            }
        }
        return out.toString();
    }
    static IptvList merge(List<IptvList> lists){
        IptvList one=new IptvList("local","Каналы");
        java.util.LinkedHashSet<String> seen=new java.util.LinkedHashSet<>();
        if(lists!=null)for(IptvList list:lists){
            if(list==null)continue;
            for(IptvChannel channel:list.channels){
                if(channel==null || !seen.add(channel.key()))continue;
                one.channels.add(channel);
            }
        }
        return one;
    }
    static List<IptvList> decode(String text){
        List<IptvList> lists=new ArrayList<>();
        if(text==null || !text.startsWith("iptv "))return lists;
        IptvList current=null;
        for(String line:text.split("\n")){
            String[] p=line.split("\t",-1);
            if(p[0].equals("LIST") && p.length>=8){
                current=new IptvList(un(p[1]),un(p[2]));
                current.operator=un(p[3]);current.country=un(p[4]);current.region=un(p[5]);
                current.city=un(p[6]);current.comment=un(p[7]);
                lists.add(current);
            }else if(p[0].equals("CH") && current!=null && p.length>=7){
                try{current.channels.add(new IptvChannel(un(p[1]),un(p[2]),Integer.parseInt(p[3]),
                    "RTP".equals(p[4])?IptvChannel.Kind.RTP:IptvChannel.Kind.UDP,un(p[5]),un(p[6])));}
                catch(RuntimeException ignored){}
            }
        }
        return lists;
    }
    private static String esc(String value){return value==null?"":value.replace("\\","\\\\").replace("\t","\\t").replace("\n"," ");}
    private static String un(String value){return value.replace("\\t","\t").replace("\\\\","\\");}
}
