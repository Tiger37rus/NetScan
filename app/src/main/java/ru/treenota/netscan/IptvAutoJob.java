package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Automatic IPTV discovery progress. Nothing is added to a playlist from here. */
final class IptvAutoJob {
    final long startedMs;
    final List<IptvAutoHint> planned=new ArrayList<>();
    volatile String stage="Поиск готовится";
    volatile boolean running,done,cancelled;
    volatile long finishedMs;
    volatile int generation;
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
        for(IptvAutoHit old:streams)if(old.key().equals(hit.key())){
            old.merge(hit);
            return;
        }
        for(IptvAutoService service:services)suggest(hit,service);
        streams.add(hit);
    }
    synchronized void ensureCandidates(){
        for(IptvAutoHint hint:planned){
            if(hint==null || hint.port<=0)continue;
            addStream(IptvAutoHit.candidate(hint));
        }
        for(IptvAutoHint hint:groups){
            if(hint==null || hint.port<=0)continue;
            addStream(IptvAutoHit.candidate(hint));
        }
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
        for(IptvAutoHit hit:streams)suggest(hit,service);
        services.add(service);
    }
    private static void suggest(IptvAutoHit hit,IptvAutoService service){
        if(hit.name.isEmpty() && !service.playlist && hit.group.equals(service.group)
            && hit.port==service.port && !service.name.equals(hit.key()) && !service.name.equals("-"))
            hit.name=IptvServiceNames.clean(service.name);
    }
    synchronized List<IptvAutoHit> streams(){return new ArrayList<>(streams);}
    synchronized List<IptvAutoHint> groups(){return new ArrayList<>(groups);}
    synchronized List<IptvAutoService> services(){return new ArrayList<>(services);}
    synchronized int confirmed(){
        int n=0;
        for(IptvAutoHit hit:streams)if(hit.mpeg)n++;
        return n;
    }
    synchronized int named(){
        int n=0;
        for(IptvAutoHit hit:streams)if(hit.mpeg && hit.hasName())n++;
        return n;
    }
    synchronized List<IptvScanHit> confirmedHits(){
        List<IptvScanHit> out=new ArrayList<>();
        for(IptvAutoHit hit:streams)if(hit.mpeg)out.add(hit.scanHit());
        return out;
    }
    void finish(long nowMs,String next){
        if(done && finishedMs>0)return;
        running=false;
        done=true;
        finishedMs=nowMs>0?nowMs:startedMs;
        if(next!=null && !next.isEmpty())stage=next;
    }
    boolean current(int token){return generation==token;}
    long elapsedMs(long nowMs){
        long end=done && finishedMs>0?finishedMs:nowMs;
        return Math.max(0,end-startedMs);
    }
    String report(long nowMs){
        String text=stage+"\n"
            +"Прошло "+(elapsedMs(nowMs)/1000)+" с\n"
            +"Подтверждённые IPTV-потоки "+confirmed()+"\nНазвания из сети "+named()+"\n"
            +"Неподтверждённые multicast-группы "+IptvSearchView.unconfirmedGroups(streams(),groups()).size()+"\n"
            +"Плейлисты и сервисы "+services().size()+"\n";
        if(plannedCount>0)text+="Проверка кандидатов: "+checked+" из "+plannedCount+"\n";
        if(IptvSearchView.showEmptyResult(done,IptvSearchView.cards(streams()).size()))text+=IptvDiscover.empty()+"\n";
        return text;
    }
}
