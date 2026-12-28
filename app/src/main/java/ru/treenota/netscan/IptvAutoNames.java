package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Second pass over every candidate with a known address and port. */
final class IptvAutoNames {
    static final int WAIT_MS=1500;
    private final IptvAutoJob job;
    private final List<IptvAutoHit> pending=new ArrayList<>();
    private int index;
    private long deadline;
    private IptvAutoHit current;
    private IptvServiceInfo info;

    IptvAutoNames(IptvAutoJob job){
        this.job=job;
        job.ensureCandidates();
        pending.addAll(IptvSearchView.cards(job.streams()));
    }

    IptvAutoHit next(long now){
        current=null;
        if(job.cancelled || job.done || index>=pending.size())return null;
        current=pending.get(index++);
        info=new IptvServiceInfo();
        deadline=now+WAIT_MS*1_000_000L;
        job.checked=index;
        job.plannedCount=pending.size();
        job.stage="Подробная проверка · "+index+" из "+pending.size();
        return current;
    }

    int remainingMs(long now){
        if(job.cancelled || job.done || current==null || current.enough())return 0;
        long ns=deadline-now;
        return ns<=0?0:(int)((ns+999_999L)/1_000_000L);
    }

    void frame(byte[] frame,int n,long now){
        if(remainingMs(now)==0)return;
        byte[] ip=IptvParse.ipv4(frame,n);
        if(ip==null)return;
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        if(udp==null || udp.dstPort!=current.port || !current.group.equals(IptvAddress.text(udp.dst)))return;
        if(!current.sourceIp.isEmpty() && !current.sourceIp.equals(IptvAddress.text(udp.src)))return;
        int offset=(ip[0]&15)*4+8;
        payload(Arrays.copyOfRange(ip,offset,offset+udp.payload),now);
    }

    void payload(byte[] data,long now){
        if(remainingMs(now)==0)return;
        current.note(data,now);
        info.feed(data);
        String title=info.name();
        if(!title.isEmpty() && !title.equals("-") && !title.equals(current.key())
                && !job.cancelled && !job.done)current.name=title;
    }
}
