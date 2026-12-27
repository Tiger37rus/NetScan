package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Measured stream facts only. Missing RTP numbers are not shown as packet loss. */
final class IptvMeter {
    enum State { WAITING, FLOWING, INTERRUPTED, TIMEOUT, STOPPED, UNAVAILABLE }
    final IptvChannel channel;
    final long startedNs;
    long firstNs,lastNs,bytes,packets;
    long windowBytes,windowPackets,windowStartNs;
    int currentBps,avgBps,minBps=Integer.MAX_VALUE,maxBps,pps;
    int tsErrors,rtpLost,rtpReceived;
    boolean ts,rtp;
    int lastSeq=-1;
    long lastRtpTs,lastArrivalNs;
    double jitter;
    String source="";
    State state=State.WAITING;
    final Set<String> igmp=new LinkedHashSet<>();
    int ethernet,multicastFrames,udp,selected,dropped,vlan;
    String lastDrop="",dropNote="";
    private final Map<String,Flow> flows=new LinkedHashMap<>();
    private static final class Flow {
        final String key,reason;
        int packets,bytes;
        Flow(String key,String reason){this.key=key;this.reason=reason;}
    }
    IptvMeter(IptvChannel channel,long startedNs){
        this.channel=channel;this.startedNs=startedNs;this.windowStartNs=startedNs;
    }
    void frame(byte[] eth,int n,long now){
        ethernet++;
        if(IptvParse.multicastMac(eth,n))multicastFrames++;
        if(IptvParse.vlan(eth,n)){
            vlan++;
            drop("кадр с VLAN, VLAN не снимается",null,0);
            return;
        }
        byte[] ip=IptvParse.ipv4(eth,n);
        if(ip==null){
            if(n>=14 && Dhcp.word(eth,12)==0x0800)drop("неполный IPv4",null,0);
            return;
        }
        if(ip[9]!=17)return;
        udp++;
        IptvParse.Udp parsed=IptvParse.udp(ip,ip.length);
        if(parsed==null){
            drop("неполный UDP",null,0);
            return;
        }
        String why=IptvParse.mismatch(parsed,channel);
        noteFlow(parsed,why.isEmpty()?"принят":why);
        if(!why.isEmpty()){
            drop(parsed.key()+" · "+why,parsed,parsed.bytes);
            return;
        }
        selected++;
        accept(ip,ip.length,parsed,now);
    }
    void packet(byte[] ip,int n,long now){
        IptvParse.Udp parsed=IptvParse.udp(ip,n);
        if(parsed==null)return;
        if(!IptvParse.mismatch(parsed,channel).isEmpty())return;
        selected++;
        accept(ip,n,parsed,now);
    }
    private void accept(byte[] ip,int n,IptvParse.Udp parsed,long now){
        if(firstNs==0)firstNs=now;
        lastNs=now;
        packets++;
        bytes+=n;
        windowBytes+=n;
        windowPackets++;
        source=IptvAddress.text(parsed.src);
        state=State.FLOWING;
        int ihl=(ip[0]&15)*4;
        byte[] payload=Arrays.copyOfRange(ip,ihl+8,ihl+8+parsed.payload);
        noteRtp(payload,now);
        noteTs(payload);
    }
    private void drop(String reason,IptvParse.Udp parsed,int size){
        dropped++;
        lastDrop=reason;
    }
    private void noteFlow(IptvParse.Udp parsed,String reason){
        String key=parsed.key();
        Flow flow=flows.get(key);
        if(flow==null){
            if(flows.size()>=12)return;
            flow=new Flow(key,reason);
            flows.put(key,flow);
        }
        flow.packets++;
        flow.bytes+=parsed.bytes;
    }
    void tick(long now,boolean linkDown,boolean cancelled,boolean keepWaiting){
        long span=now-windowStartNs;
        if(span>=1_000_000_000L){
            currentBps=(int)(windowBytes*8_000_000_000L/span);
            pps=(int)(windowPackets*1_000_000_000L/span);
            if(windowBytes>0){
                if(currentBps<minBps)minBps=currentBps;
                if(currentBps>maxBps)maxBps=currentBps;
            }
            windowBytes=0;windowPackets=0;windowStartNs=now;
        }
        if(firstNs>0 && lastNs>firstNs)avgBps=(int)(bytes*8_000_000_000L/(lastNs-firstNs));
        if(cancelled){state=State.STOPPED;return;}
        if(linkDown && firstNs>0){state=State.INTERRUPTED;return;}
        if(firstNs==0 && now-startedNs>=10_000_000_000L && !keepWaiting)state=State.TIMEOUT;
        else if(firstNs==0)state=State.WAITING;
        else if(linkDown)state=State.INTERRUPTED;
        else if(lastNs>0 && now-lastNs>3_000_000_000L)state=State.INTERRUPTED;
        else state=State.FLOWING;
    }
    String report(){
        StringBuilder s=new StringBuilder();
        s.append(title()).append('\n');
        s.append(channel.name).append('\n');
        s.append("Адрес ").append(channel.group).append(':').append(channel.port).append('\n');
        s.append("Тип ").append(channel.kind==IptvChannel.Kind.RTP?"RTP":"UDP").append('\n');
        s.append("Источник ").append(source.isEmpty()?"ещё не виден":source).append('\n');
        s.append("Первый пакет ").append(firstNs==0?"нет":((firstNs-startedNs)/1_000_000L)+" мс").append('\n');
        s.append("Битрейт сейчас ").append(packets==0?"нет":kbps(currentBps)).append('\n');
        s.append("Средний ").append(packets==0?"нет":kbps(avgBps)).append('\n');
        s.append("Минимум ").append(minBps==Integer.MAX_VALUE?"нет":kbps(minBps)).append('\n');
        s.append("Максимум ").append(maxBps==0?"нет":kbps(maxBps)).append('\n');
        s.append("Пакетов в секунду ").append(packets==0?"нет":String.valueOf(pps)).append('\n');
        s.append("Пакетов ").append(packets).append('\n');
        s.append("Данные ").append(bytes).append(" Б\n");
        s.append("Ethernet-кадров ").append(ethernet).append('\n');
        s.append("Multicast-кадров ").append(multicastFrames).append('\n');
        s.append("UDP-пакетов ").append(udp).append('\n');
        s.append("UDP выбранного потока ").append(selected).append('\n');
        s.append("Отброшено ").append(dropped).append('\n');
        if(vlan>0)s.append("Кадров VLAN ").append(vlan).append('\n');
        if(!flows.isEmpty()){
            s.append("Обнаруженные UDP-потоки\n");
            List<Flow> rows=new ArrayList<>(flows.values());
            rows.sort((a,b)->Integer.compare(b.packets,a.packets));
            for(Flow flow:rows)
                s.append(flow.key).append(" · пакетов ").append(flow.packets)
                    .append(" · ").append(flow.bytes).append(" Б · ").append(flow.reason).append('\n');
        }
        long end=lastNs==0?startedNs:Math.max(lastNs,startedNs);
        s.append("Приём ").append((end-startedNs)/1_000_000_000L).append(" с\n");
        s.append("IGMP ").append(igmp.isEmpty()?"версия не подтверждена":String.join(", ",igmp)).append('\n');
        s.append("MPEG-TS ").append(ts?"есть":"не обнаружен").append('\n');
        if(ts)s.append("Ошибки последовательности MPEG-TS ").append(tsErrors).append('\n');
        if(rtp){
            s.append("RTP потери ").append(rtpLost).append(" · принято ").append(rtpReceived).append('\n');
            s.append("RTP jitter ").append(Math.round(jitter)).append('\n');
        }else s.append("Потери UDP не измеряются: нет номеров RTP.\n");
        if(state==State.TIMEOUT)s.append("Можно продолжить ожидание.\n");
        return s.toString();
    }
    static String unavailable(){
        return "Диагностика недоступна на текущем адаптере.\n";
    }
    private String title(){
        if(state==State.WAITING)return "Ожидание потока";
        if(state==State.FLOWING)return "Поток принимается";
        if(state==State.INTERRUPTED)return "Поток прервался";
        if(state==State.TIMEOUT)return "Поток не обнаружен за 10 с";
        if(state==State.STOPPED)return "Поток остановлен";
        return "Диагностика недоступна";
    }
    private static String kbps(int bps){return (bps/1000)+" кбит/с";}
    private void noteRtp(byte[] udp,long now){
        if(udp.length<12 || (udp[0]&0xc0)!=0x80)return;
        rtp=true;
        int seq=Dhcp.word(udp,2);
        long ts=((long)Dhcp.word(udp,4)<<16)|Dhcp.word(udp,6);
        if(lastSeq>=0){
            int gap=(seq-lastSeq)&0xffff;
            if(gap>1 && gap<3000)rtpLost+=gap-1;
            long transit=(now-lastArrivalNs)-(ts-lastRtpTs);
            if(transit<0)transit=-transit;
            jitter+= (transit-jitter)/16.0;
        }
        lastSeq=seq;
        lastRtpTs=ts;
        lastArrivalNs=now;
        rtpReceived++;
    }
    private void noteTs(byte[] udp){
        int at=rtp && udp.length>12?12:0;
        if(udp.length-at<188 || (udp[at]&255)!=0x47)return;
        ts=true;
        int pid=((udp[at+1]&0x1f)<<8)|(udp[at+2]&255);
        int cc=udp[at+3]&15;
        Integer previous=ccOf(pid);
        if(previous!=null){
            int expect=(previous+1)&15;
            if(cc!=expect && (udp[at+3]&0x20)==0)tsErrors++;
        }
        remember(pid,cc);
    }
    private final int[] pids=new int[32];
    private final int[] ccs=new int[32];
    private final boolean[] used=new boolean[32];
    private Integer ccOf(int pid){
        for(int i=0;i<pids.length;i++)if(used[i] && pids[i]==pid)return ccs[i];
        return null;
    }
    private void remember(int pid,int cc){
        for(int i=0;i<pids.length;i++)if(used[i] && pids[i]==pid){ccs[i]=cc;return;}
        for(int i=0;i<pids.length;i++)if(!used[i]){used[i]=true;pids[i]=pid;ccs[i]=cc;return;}
    }
}
