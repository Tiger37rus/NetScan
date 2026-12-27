package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Passive IPTV hints from frames already received. IGMP alone is not a channel. */
final class IptvDiscover {
    static final String SAP_GROUP="224.2.127.254";
    static final int SAP_PORT=9875;
    static final String SSDP_GROUP="239.255.255.250";
    static final int SSDP_PORT=1900;
    static final String MDNS_GROUP="224.0.0.251";
    static final int MDNS_PORT=5353;
    static final int MAX_ACTIVE=64;
    final List<IptvAutoHit> streams=new ArrayList<>();
    final List<IptvAutoHint> groups=new ArrayList<>();
    final List<IptvAutoService> services=new ArrayList<>();
    private final Set<String> streamKeys=new LinkedHashSet<>();
    private final Set<String> groupKeys=new LinkedHashSet<>();
    private final Set<String> serviceKeys=new LinkedHashSet<>();
    void frame(byte[] frame,int n,long now){
        byte[] ip=IptvParse.ipv4(frame,n);
        if(ip==null)return;
        igmp(ip);
        dhcp(ip);
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        if(udp==null)return;
        int ihl=(ip[0]&15)*4;
        byte[] payload=java.util.Arrays.copyOfRange(ip,ihl+8,Math.min(ip.length,ihl+8+udp.payload));
        String dst=IptvAddress.text(udp.dst);
        String src=IptvAddress.text(udp.src);
        if(IptvAddress.multicast(dst))udpMulticast(dst,udp.dstPort,src,payload,now);
        sap(udp,payload);
        ssdp(payload);
        mdns(udp,payload);
    }
    void igmp(byte[] ip){
        int kind=Igmp.type(ip,ip.length);
        if(kind==0)return;
        int ihl=(ip[0]&15)*4;
        if(kind==Igmp.V2_REPORT || kind==Igmp.LEAVE || kind==0x12){
            if(ihl+8<=ip.length)rememberGroup(IptvAddress.text(java.util.Arrays.copyOfRange(ip,ihl+4,ihl+8)),"IGMP");
        }else if(kind==Igmp.QUERY && ihl+8<=ip.length){
            String group=IptvAddress.text(java.util.Arrays.copyOfRange(ip,ihl+4,ihl+8));
            if(IptvAddress.multicast(group) && !group.equals("0.0.0.0"))rememberGroup(group,"IGMP");
        }else if(kind==Igmp.V3_REPORT){
            v3(ip,ihl);
        }
    }
    void dhcp(byte[] ip){
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        if(udp==null || (udp.srcPort!=67 && udp.dstPort!=67 && udp.srcPort!=68 && udp.dstPort!=68))return;
        int ihl=(ip[0]&15)*4;
        int boot=ihl+8;
        if(ip.length<boot+240)return;
        if(ip[boot]!=1 && ip[boot]!=2)return;
        for(int i=boot+240;i<ip.length;){
            int tag=ip[i++]&255;
            if(tag==0)continue;
            if(tag==255)break;
            if(i>=ip.length)break;
            int len=ip[i++]&255;
            if(i+len>ip.length)break;
            if(tag==43 || tag==125 || tag==60){
                String text=printable(ip,i,len);
                urls(text,"DHCP option "+tag);
                multicastHints(text,"DHCP option "+tag);
            }
            i+=len;
        }
    }
    static boolean playlistUrl(String url){
        if(url==null)return false;
        String text=url.trim();
        String lower=text.toLowerCase(Locale.US);
        if(!lower.startsWith("http://") && !lower.startsWith("https://"))return false;
        if(lower.contains(" ") || lower.contains("\n"))return false;
        return lower.contains(".m3u8") || lower.contains(".m3u") || lower.contains("/iptv")
            || lower.contains("playlist") || lower.contains("get.php?");
    }
    static List<IptvAutoHint> limit(List<IptvAutoHint> candidates){
        List<IptvAutoHint> out=new ArrayList<>();
        if(candidates==null)return out;
        Set<String> seen=new LinkedHashSet<>();
        for(IptvAutoHint hint:candidates){
            if(hint==null || !IptvAddress.multicast(hint.group) || !IptvAddress.port(hint.port))continue;
            if(!seen.add(hint.key()))continue;
            out.add(hint);
            if(out.size()>=MAX_ACTIVE)break;
        }
        return out;
    }
    static String empty(){
        return "Доступные IPTV-потоки не обнаружены";
    }
    private void udpMulticast(String dst,int port,String src,byte[] payload,long now){
        rememberGroup(dst+":"+port,"UDP multicast");
        if(!IptvScan.mpegTs(payload))return;
        String key=dst+":"+port;
        if(!streamKeys.add(key)){
            for(IptvAutoHit hit:streams)if(hit.key().equals(key))hit.note(payload,now);
            return;
        }
        boolean rtp=payload.length>=12 && (payload[0]&0xc0)==0x80 && payload.length>12 && (payload[12]&255)==0x47;
        streams.add(new IptvAutoHit(dst,port,src,rtp?"RTP MPEG-TS":"MPEG-TS",true,rtp,"пассивный UDP", "", payload, now));
    }
    private void sap(IptvParse.Udp udp,byte[] payload){
        if(udp.dstPort!=SAP_PORT && udp.srcPort!=SAP_PORT)return;
        if(payload==null || payload.length<8)return;
        int auth=(payload[1]&255)*4;
        int at=4+(((payload[0]&0x10)!=0)?16:4)+auth;
        if(at>=payload.length)return;
        String text=new String(payload,at,payload.length-at,StandardCharsets.ISO_8859_1);
        int sdp=text.indexOf("v=0");
        if(sdp<0)sdp=text.indexOf("application/sdp");
        if(sdp>=0 && text.startsWith("application/sdp",sdp))sdp=text.indexOf("v=0",sdp);
        if(sdp<0)return;
        sdp(text.substring(sdp),"SAP/SDP");
    }
    void sdp(String text,String origin){
        if(text==null)return;
        String name="",group="",url="";
        int port=0;
        for(String raw:text.split("\n")){
            String line=raw.trim();
            if(line.startsWith("s="))name=line.substring(2).trim();
            else if(line.startsWith("c=") && line.contains("IP4")){
                String[] parts=line.substring(line.indexOf("IP4")+3).trim().split("[/\\s]");
                if(parts.length>0)group=parts[0].trim();
            }else if(line.startsWith("m=") ){
                String[] parts=line.substring(2).trim().split("\\s+");
                if(parts.length>=2)try{port=Integer.parseInt(parts[1]);}catch(NumberFormatException ignored){}
            }else if(line.startsWith("u=")){
                url=line.substring(2).trim();
            }else if(line.startsWith("a=uri:")){
                url=line.substring(6).trim();
            }
        }
        if(IptvAddress.multicast(group) && IptvAddress.port(port)){
            rememberGroup(group+":"+port,origin);
            addService(name.isEmpty()?group+":"+port:name,group,port,url,origin,false);
        }
        if(playlistUrl(url))addService(name.isEmpty()?"Плейлист":name,"",0,url,origin,true);
        urls(text,origin);
    }
    private void ssdp(byte[] payload){
        if(payload==null || payload.length<8)return;
        String text=new String(payload,StandardCharsets.ISO_8859_1);
        String upper=text.toUpperCase(Locale.US);
        if(!upper.contains("HTTP/1.") && !upper.startsWith("NOTIFY") && !upper.startsWith("M-SEARCH"))return;
        String location=header(text,"LOCATION");
        String server=header(text,"SERVER");
        String st=header(text,"ST");
        if(st.isEmpty())st=header(text,"NT");
        boolean iptv=looksIptv(server+" "+st+" "+location);
        if(playlistUrl(location))addService(st.isEmpty()?"SSDP":st,"",0,location,"SSDP",true);
        else if(iptv && location.startsWith("http"))addService(st.isEmpty()?"SSDP":st,"",0,location,"SSDP",false);
        urls(text,"SSDP");
    }
    private void mdns(IptvParse.Udp udp,byte[] payload){
        if(udp.dstPort!=MDNS_PORT && udp.srcPort!=MDNS_PORT)return;
        if(payload==null || payload.length<12)return;
        String text=printable(payload,0,payload.length);
        if(looksIptv(text))addService("mDNS","",0,"", "mDNS",false);
        urls(text,"mDNS");
        multicastHints(text,"mDNS");
    }
    private void v3(byte[] ip,int ihl){
        if(ihl+8>ip.length)return;
        int records=Dhcp.word(ip,ihl+6);
        int at=ihl+8;
        for(int i=0;i<records && at+8<=ip.length;i++){
            int sources=Dhcp.word(ip,at+2);
            int aux=ip[at+1]&255;
            String group=IptvAddress.text(java.util.Arrays.copyOfRange(ip,at+4,at+8));
            rememberGroup(group,"IGMP");
            at+=8+sources*4+aux*4;
        }
    }
    private void rememberGroup(String group,String origin){
        String key=group.contains(":")?group:group;
        if(group.contains(":")){
            String[] parts=group.split(":");
            if(parts.length!=2 || !IptvAddress.multicast(parts[0]))return;
        }else if(!IptvAddress.multicast(group) || group.startsWith("224.0.0."))return;
        if(!groupKeys.add(origin+"|"+key))return;
        groups.add(new IptvAutoHint(group.contains(":")?group.split(":")[0]:group,
            group.contains(":")?parsePort(group):0,origin,false));
    }
    private void addService(String name,String group,int port,String url,String origin,boolean playlist){
        String key=origin+"|"+name+"|"+group+"|"+port+"|"+url;
        if(!serviceKeys.add(key))return;
        services.add(new IptvAutoService(name,group,port,url,origin,playlist));
    }
    private void urls(String text,String origin){
        if(text==null)return;
        for(String part:text.split("[\\s\"'<>]+")){
            String url=part.startsWith("u=") ? part.substring(2) : part;
            if(playlistUrl(url))addService("Плейлист","",0,url,origin,true);
        }
    }
    private void multicastHints(String text,String origin){
        if(text==null)return;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("\\b(2(?:2[4-9]|3[0-9])(?:\\.\\d{1,3}){3})(?::(\\d{1,5}))?").matcher(text);
        while(m.find()){
            String group=m.group(1);
            int port=m.group(2)==null?0:parsePort("x:"+m.group(2));
            if(IptvAddress.multicast(group))rememberGroup(port>0?group+":"+port:group,origin);
        }
    }
    private static boolean looksIptv(String text){
        if(text==null)return false;
        String lower=text.toLowerCase(Locale.US);
        return lower.contains("iptv") || lower.contains("mpeg") || lower.contains("m3u") || lower.contains("dvb");
    }
    private static String header(String text,String name){
        for(String line:text.split("\n")){
            String trim=line.trim();
            if(trim.regionMatches(true,0,name+":",0,name.length()+1))
                return trim.substring(name.length()+1).trim();
        }
        return "";
    }
    private static String printable(byte[] data,int at,int len){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<len && at+i<data.length;i++){
            int v=data[at+i]&255;
            out.append(v>=32 && v<127?(char)v:' ');
        }
        return out.toString();
    }
    private static int parsePort(String groupPort){
        try{return Integer.parseInt(groupPort.substring(groupPort.indexOf(':')+1));}
        catch(RuntimeException e){return 0;}
    }
}
