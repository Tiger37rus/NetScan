package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Automatic IPTV discovery progress. Nothing is added to a playlist from here. */
final class IptvAutoJob {
    final long startedMs;
    final List<IptvAutoHint> planned=new ArrayList<>();
    volatile String stage="Поиск готовится";
    volatile boolean running,done,cancelled;
    volatile int checked,plannedCount;
    private final List<IptvAutoHit> streams=new ArrayList<>();
    private final List<IptvAutoHint> groups=new ArrayList<>();
    private final List<IptvAutoService> services=new ArrayList<>();
    IptvAutoJob(long startedMs){this.startedMs=startedMs;this.running=true;}
    synchronized void take(IptvDiscover discover){
        if(discover==null)return;
        for(IptvAutoHit hit:discover.streams)addStream(hit);
        for(IptvAutoHint hint:discover.groups)addGroup(hint);
        for(IptvAutoService service:discover.services)addService(service);
    }
    synchronized void addStream(IptvAutoHit hit){
        if(hit==null)return;
        for(IptvAutoHit old:streams)if(old.key().equals(hit.key()))return;
        streams.add(hit);
    }
    synchronized void addGroup(IptvAutoHint hint){
        if(hint==null)return;
        for(IptvAutoHint old:groups)if(old.key().equals(hint.key()) && old.origin.equals(hint.origin))return;
        groups.add(hint);
    }
    synchronized void addService(IptvAutoService service){
        if(service==null)return;
        for(IptvAutoService old:services)
            if(old.origin.equals(service.origin) && old.url.equals(service.url) && old.name.equals(service.name)
                && old.group.equals(service.group) && old.port==service.port)return;
        services.add(service);
    }
    synchronized List<IptvAutoHit> streams(){return new ArrayList<>(streams);}
    synchronized List<IptvAutoHint> groups(){return new ArrayList<>(groups);}
    synchronized List<IptvAutoService> services(){return new ArrayList<>(services);}
    synchronized int confirmed(){
        int n=0;
        for(IptvAutoHit hit:streams)if(hit.mpeg)n++;
        return n;
    }
    synchronized List<IptvScanHit> confirmedHits(){
        List<IptvScanHit> out=new ArrayList<>();
        for(IptvAutoHit hit:streams)if(hit.mpeg)out.add(hit.scanHit());
        return out;
    }
    long elapsedMs(long nowMs){return Math.max(0,nowMs-startedMs);}
    String report(long nowMs){
        String text=stage+"\n"
            +"Прошло "+(elapsedMs(nowMs)/1000)+" с\n"
            +"Подтверждённые потоки "+confirmed()+"\n"
            +"Обнаруженные группы "+groups().size()+"\n"
            +"Плейлисты и сервисы "+services().size()+"\n";
        if(plannedCount>0)text+="Проверка известных адресов: "+checked+" из "+plannedCount+"\n";
        if(done && confirmed()==0)text+=IptvDiscover.empty()+"\n";
        return text;
    }
}
