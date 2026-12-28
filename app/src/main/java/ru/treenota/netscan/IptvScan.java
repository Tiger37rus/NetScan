package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Isolated IPTV range scan. Does not start the player or change playlist storage rules. */
final class IptvScan {
    static final int MAX_ADDRESSES=1024;
    static final int MIN_WAIT_MS=200;
    static final int MAX_WAIT_MS=10000;
    static final String NONE="Поток не обнаружен за время проверки";
    final String start,end;
    final int port,waitMs;
    private IptvScan(String start,String end,int port,int waitMs){
        this.start=start;this.end=end;this.port=port;this.waitMs=waitMs;
    }
    static IptvScan parse(String start,String end,String portText,String waitText){
        if(!IptvAddress.multicast(start) || !IptvAddress.multicast(end))
            throw new IllegalArgumentException("Нужны multicast-адреса IPv4");
        int port=number(portText,"Порт от 1 до 65535");
        if(!IptvAddress.port(port))throw new IllegalArgumentException("Порт от 1 до 65535");
        int wait=number(waitText,"Время ожидания от 200 до 10000 мс");
        if(wait<MIN_WAIT_MS || wait>MAX_WAIT_MS)
            throw new IllegalArgumentException("Время ожидания от 200 до 10000 мс");
        if(compare(start,end)>0)throw new IllegalArgumentException("Начальный адрес больше конечного");
        IptvScan scan=new IptvScan(start.trim(),end.trim(),port,wait);
        if(scan.size()>MAX_ADDRESSES)
            throw new IllegalArgumentException("Диапазон больше "+MAX_ADDRESSES+" адресов");
        return scan;
    }
    int size(){return value(end)-value(start)+1;}
    String address(int index){
        if(index<0 || index>=size())throw new IllegalArgumentException("Адрес вне диапазона");
        return text(value(start)+index);
    }
    static boolean mpegTs(byte[] udp){
        return IptvTs.mediaOffset(udp)>=0;
    }
    static String format(byte[] udp){
        if(udp==null)return "формат не распознан";
        if(udp.length>=188 && (udp[0]&255)==0x47)return "MPEG-TS";
        if(udp.length>=200 && (udp[0]&0xc0)==0x80 && (udp[12]&255)==0x47)return "RTP MPEG-TS";
        return "UDP, формат не распознан";
    }
    static int addConfirmed(IptvList list,List<IptvScanHit> hits){
        if(list==null || hits==null)return 0;
        int added=0;
        for(IptvScanHit hit:hits){
            if(hit==null || !hit.mpeg)continue;
            if(list.find(hit.key())!=null)continue;
            list.channels.add(new IptvChannel(hit.group+":"+hit.port,hit.group,hit.port,
                hit.rtp?IptvChannel.Kind.RTP:IptvChannel.Kind.UDP,"","Найден поиском"));
            added++;
        }
        return added;
    }
    private static int number(String text,String error){
        try{return Integer.parseInt(text==null?"":text.trim());}
        catch(RuntimeException e){throw new IllegalArgumentException(error);}
    }
    private static int compare(String left,String right){return Integer.compare(value(left),value(right));}
    private static int value(String text){
        byte[] ip=IptvAddress.parse(text);
        return ((ip[0]&255)<<24)|((ip[1]&255)<<16)|((ip[2]&255)<<8)|(ip[3]&255);
    }
    private static String text(int value){
        return ((value>>>24)&255)+"."+((value>>>16)&255)+"."+((value>>>8)&255)+"."+(value&255);
    }
    static final class Probe {
        final String group;
        final int port;
        int packets,bytes,mpegPackets,otherPackets;
        long firstNs,lastNs;
        boolean rtp;
        private final IptvServiceInfo service=new IptvServiceInfo();
        Probe(String group,int port){this.group=group;this.port=port;}
        void accept(byte[] payload,long now){
            packets++;
            bytes+=payload==null?0:payload.length;
            if(firstNs==0)firstNs=now;
            lastNs=now;
            if(mpegTs(payload)){
                mpegPackets++;
                service.feed(payload);
                if(payload!=null && payload.length>=12 && (payload[0]&0xc0)==0x80 && payload.length>12 && (payload[12]&255)==0x47)
                    rtp=true;
            }else otherPackets++;
        }
        IptvScanHit hit(){
            if(packets==0)return null;
            int bps=0;
            if(firstNs>0 && lastNs>firstNs)bps=(int)(bytes*8_000_000_000L/(lastNs-firstNs));
            boolean mpeg=mpegPackets>0;
            String format=mpeg?(rtp?"RTP MPEG-TS":"MPEG-TS"):"UDP, формат не распознан";
            return new IptvScanHit(group,port,mpeg,rtp,format,bps,packets,service.access());
        }
        String miss(){return NONE;}
    }
}
