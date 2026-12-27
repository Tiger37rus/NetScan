package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Live scan progress. The player is not started from this object. */
final class IptvScanJob {
    final IptvScan range;
    final long startedMs;
    volatile int checked;
    volatile String current="";
    volatile String status="Поиск готовится";
    volatile boolean running,done,cancelled;
    volatile long finishedMs;
    volatile int generation;
    private final List<IptvScanHit> hits=new ArrayList<>();
    IptvScanJob(IptvScan range,long startedMs){
        this.range=range;this.startedMs=startedMs;this.running=true;
        this.current=range.address(0);
    }
    synchronized void add(IptvScanHit hit){
        if(hit!=null)hits.add(hit);
    }
    synchronized List<IptvScanHit> hits(){return new ArrayList<>(hits);}
    synchronized int found(){
        int n=0;
        for(IptvScanHit hit:hits)if(hit.mpeg)n++;
        return n;
    }
    synchronized int unknown(){
        int n=0;
        for(IptvScanHit hit:hits)if(!hit.mpeg)n++;
        return n;
    }
    int percent(){
        if(range.size()<=0)return 0;
        return Math.min(100,checked*100/range.size());
    }
    void finish(long nowMs,String next){
        if(done && finishedMs>0)return;
        running=false;
        done=true;
        finishedMs=nowMs>0?nowMs:startedMs;
        if(next!=null && !next.isEmpty())status=next;
    }
    boolean current(int token){return generation==token;}
    long elapsedMs(long nowMs){
        long end=done && finishedMs>0?finishedMs:nowMs;
        return Math.max(0,end-startedMs);
    }
    String report(long nowMs){
        return status+"\n"
            +"Сейчас "+(current.isEmpty()?"нет":current+":"+range.port)+"\n"
            +"Проверено "+checked+" из "+range.size()+"\n"
            +"Выполнение "+percent()+"%\n"
            +"Найдено потоков "+found()+"\n"
            +"Нераспознанный UDP "+unknown()+"\n"
            +"Прошло "+(elapsedMs(nowMs)/1000)+" с\n";
    }
}
