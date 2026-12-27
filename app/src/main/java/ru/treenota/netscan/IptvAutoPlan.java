package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Collects limited known addresses. This is not a scan of the whole multicast space. */
final class IptvAutoPlan {
    static List<IptvAutoHint> candidates(IptvList book,String saved,IptvAutoJob job){
        List<IptvAutoHint> raw=new ArrayList<>();
        if(book!=null)for(IptvChannel channel:book.channels)
            raw.add(new IptvAutoHint(channel.group,channel.port,"локальный плейлист",false));
        if(saved!=null)for(String item:saved.split(",")){
            String[] parts=item.trim().split(":");
            if(parts.length!=2)continue;
            try{raw.add(new IptvAutoHint(parts[0],Integer.parseInt(parts[1]),"ранее найденный поток",false));}
            catch(NumberFormatException ignored){}
        }
        if(job!=null){
            for(IptvAutoService service:job.services())
                if(IptvAddress.multicast(service.group) && IptvAddress.port(service.port))
                    raw.add(new IptvAutoHint(service.group,service.port,service.origin,false));
            for(IptvAutoHint hint:job.groups())
                if(hint.port>0)raw.add(hint);
        }
        return IptvDiscover.limit(raw);
    }
    static String save(List<IptvAutoHit> hits){
        StringBuilder out=new StringBuilder();
        if(hits==null)return "";
        for(IptvAutoHit hit:hits){
            if(hit==null || !hit.mpeg)continue;
            if(out.length()>0)out.append(',');
            out.append(hit.key());
        }
        return out.toString();
    }
}
