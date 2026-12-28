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
    int tsErrors;
    private final IptvRtpStats sequence=new IptvRtpStats();
    private final IptvQuality quality=new IptvQuality();
    boolean ts,rtp;
    String source="";
    State state=State.WAITING;
    final Set<String> igmp=new LinkedHashSet<>();
    int ethernet,multicastFrames,udp,selected,dropped,vlan;
    String lastDrop="",dropNote="";
    IptvTap tap;
    IptvMembership membership;
    boolean systemEthernet;
    final IptvTs mpeg=new IptvTs();
    long tsBytes;
    int tsBps;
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
        if(packets==0)firstNs=windowStartNs=now;
        lastNs=now;
        packets++;
        bytes+=n;
        windowBytes+=n;
        windowPackets++;
        source=IptvAddress.text(parsed.src);
        state=State.FLOWING;
        int ihl=(ip[0]&15)*4;
        byte[] payload=Arrays.copyOfRange(ip,ihl+8,ihl+8+parsed.payload);
        int offset=IptvTs.mediaOffset(payload);
        if(offset>=0){
            int before=mpeg.damaged;
            boolean gap=offset==12 && sequence.accept(payload,now);
            rtp=sequence.received>0;
            mpeg.feed(payload);
            tsBytes+=(payload.length-offset)/188*188;
            quality.packet(now,mpeg.errors!=tsErrors,mpeg.damaged!=before,gap);
        }
        ts=mpeg.seen;
        tsErrors=mpeg.errors;
        if(tap!=null)tap.payload(payload,now);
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
        update(now,linkDown,cancelled,keepWaiting);
        quality.tick(now,state);
    }
    private void update(long now,boolean linkDown,boolean cancelled,boolean keepWaiting){
        long span=now-windowStartNs;
        if(span>=1_000_000_000L){
            currentBps=(int)(windowBytes*8_000_000_000.0/span);
            tsBps=currentBps;
            pps=(int)(windowPackets*1_000_000_000L/span);
            if(windowBytes>0){
                if(currentBps<minBps)minBps=currentBps;
                if(currentBps>maxBps)maxBps=currentBps;
            }
            windowBytes=0;windowPackets=0;windowStartNs=now;
        }
        if(packets>1 && lastNs>firstNs)avgBps=(int)(bytes*8_000_000_000.0/(lastNs-firstNs));
        if(cancelled){state=State.STOPPED;return;}
        if(linkDown && packets>0){state=State.INTERRUPTED;return;}
        if(packets==0 && now-startedNs>=10_000_000_000L && !keepWaiting)state=State.TIMEOUT;
        else if(packets==0)state=State.WAITING;
        else if(linkDown)state=State.INTERRUPTED;
        else if(packets>0 && now-lastNs>3_000_000_000L)state=State.INTERRUPTED;
        else state=State.FLOWING;
    }
    private State reportedState;
    private long reportedAt;
    // Keep measuring every packet. Limit only the construction of live UI strings.
    boolean reportDue(long ns){
        if(state==reportedState && ns-reportedAt<250_000_000L)return false;
        reportedState=state;
        reportedAt=ns;
        return true;
    }
    String report(){
        StringBuilder s=new StringBuilder();
        s.append(title()).append('\n');
        s.append(channel.name).append('\n');
        s.append("Адрес ").append(channel.group).append(':').append(channel.port).append('\n');
        s.append("Тип ").append(channel.kind==IptvChannel.Kind.RTP?"RTP":"UDP").append('\n');
        s.append("Источник ").append(source.isEmpty()?"ещё не виден":source).append('\n');
        s.append("Первый пакет ").append(packets==0?"нет":((firstNs-startedNs)/1_000_000L)+" мс").append('\n');
        s.append("Битрейт сети ").append(packets==0?"нет":kbps(currentBps)).append('\n');
        s.append("Данные MPEG-TS ").append(tsBytes).append(" Б\n");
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
        long duration=packets==0?0:Math.max(0,lastNs-firstNs);
        s.append("Приём ").append(duration/1_000_000_000L).append(" с\n");
        if(membership!=null)s.append(membership.description()).append('\n');
        else if(systemEthernet)s.append("IGMP · управляет Android\n");
        if(!igmp.isEmpty())s.append("IGMP в сети · ").append(String.join(", ",igmp)).append('\n');
        s.append("MPEG-TS ").append(ts?"есть":"не обнаружен").append('\n');
        if(ts)s.append("Ошибки последовательности MPEG-TS ").append(tsErrors).append('\n');
        s.append(IptvQuality.STATUS).append(quality.status()).append('\n');
        s.append(IptvQuality.DETAIL).append(quality.detail()).append('\n');
        if(ts){
            s.append("Повреждено пакетов TS · ").append(mpeg.damaged).append('\n');
            s.append("Паузы от 500 мс · ").append(quality.pauses()).append('\n');
            s.append("Наибольший интервал · ").append(quality.maxMs()).append(" мс\n");
        }
        if(ts)s.append(mpeg.service.description()).append('\n');
        if(!mpeg.service.name().isEmpty())s.append("Название в потоке · ").append(mpeg.service.name()).append('\n');
        if(!mpeg.allVideo().isEmpty())s.append("Видео во всём потоке ").append(mpeg.allVideo()).append('\n');
        if(!mpeg.allAudio().isEmpty())s.append("Аудио во всём потоке ").append(mpeg.allAudio()).append('\n');
        if(!mpeg.video().isEmpty())s.append("Видео выбранной программы ").append(mpeg.video()).append('\n');
        if(!mpeg.audio().isEmpty())s.append("Аудио выбранной программы ").append(mpeg.audio()).append('\n');
        if(rtp){
            s.append("RTP потери ").append(sequence.lost).append(" (оценка) · принято ").append(sequence.received).append('\n');
            if(sequence.measured)s.append("Джиттер RTP · ").append(Math.round(sequence.jitterMs()*10)/10.0).append(" мс\n");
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
}
