package ru.treenota.netscan;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

/** One IPv4 membership per raw Ethernet receiver. Android sockets remain kernel-managed. */
final class IptvMembership {
    enum Mode {
        AUTO("Авто"), V2("IGMPv2"), V3("IGMPv3");
        final String title;
        Mode(String title){this.title=title;}
        static Mode read(String stored){
            for(Mode m:values())if(m.name().equals(stored))return m;
            return AUTO;
        }
    }
    private final Mode mode;
    private final LanMarker.Output out;
    private final byte[] mac,local;
    private byte[] group,source;
    private boolean v3,querierV3,sent,sentV3;
    private long repeatAt=Long.MAX_VALUE,replyAt=Long.MAX_VALUE;
    private String lastQuery="";

    IptvMembership(Mode mode,LanMarker.Output out,byte[] mac,byte[] local){
        this.mode=mode;this.out=out;this.mac=mac;this.local=local;
    }
    boolean join(String address,String sender,long now){
        leave();
        if(!IptvAddress.multicast(address))return false;
        group=IptvAddress.parse(address);
        source=mode==Mode.V2?null:IptvAddress.parse(sender);
        v3=mode==Mode.V3 || mode==Mode.AUTO && (source!=null || querierV3);
        sent=send(v3?Igmp.v3(local,group,source):Igmp.v2(local,group,false));
        sentV3=v3;
        if(!sent){group=null;return false;}
        if(v3)repeatAt=now+ThreadLocalRandom.current().nextLong(250,1001)*1_000_000L;
        return true;
    }
    void leave(){
        if(group==null)return;
        if(v3)send(Igmp.v3Record(local,group,source,source==null?3:6));
        else send(Igmp.v2(local,group,true));
        group=null;source=null;
        repeatAt=replyAt=Long.MAX_VALUE;
    }
    void query(byte[] ip,long now){
        if(ip==null || Igmp.type(ip,ip.length)!=Igmp.QUERY)return;
        int h=(ip[0]&15)*4,len=ip.length-h;
        if(Dhcp.sum(ip,h,len,0)!=65535 || (Dhcp.word(ip,6)&0x3fff)!=0)return;
        boolean newer=len>=12;
        int count=newer?Dhcp.word(ip,h+10):0;
        if(len!=(newer?12+4*count:8))return;
        boolean general=Dhcp.word(ip,h+4)==0 && Dhcp.word(ip,h+6)==0;
        if(general && count!=0)return;
        if(!general && (group==null || !Igmp.asks(ip,ip.length,group)))return;
        lastQuery=newer?"IGMPv3":ip[h+1]==0?"IGMPv1":"IGMPv2";
        if(general)querierV3=newer;
        if(group==null)return;
        if(count>0 && source!=null){
            boolean match=false;
            for(int i=h+12;i<ip.length;i+=4)
                if(Dhcp.word(ip,i)==Dhcp.word(source,0) && Dhcp.word(ip,i+2)==Dhcp.word(source,2))match=true;
            if(!match)return;
        }
        if(mode==Mode.AUTO && source==null && general && v3!=newer){
            v3=newer;repeatAt=Long.MAX_VALUE;
        }
        int code=ip[h+1]&255;
        if(newer && code>=128)code=((code&15)|16)<<(((code>>4)&7)+3);
        long bound=(code==0?100L:code)*100_000_000L;
        replyAt=Math.min(replyAt,now+ThreadLocalRandom.current().nextLong(bound));
    }
    void tick(long now){
        if(group==null)return;
        if(now>=repeatAt){
            repeatAt=Long.MAX_VALUE;
            send(Igmp.v3(local,group,source));
        }
        if(now>=replyAt){
            replyAt=Long.MAX_VALUE;
            if(send(v3?Igmp.v3Record(local,group,source,source==null?2:1):Igmp.v2(local,group,false)))sentV3=v3;
        }
    }
    String description(){
        return "IGMP · "+mode.title+" · "+(sent?"отправлен "+(sentV3?"IGMPv3":"IGMPv2"):"подписка не отправлена")
            +(lastQuery.isEmpty()?"":" · запрос "+lastQuery);
    }
    private boolean send(byte[] ip){
        byte[] frame=new byte[Math.max(60,14+ip.length)];
        System.arraycopy(IptvAddress.mac(Arrays.copyOfRange(ip,16,20)),0,frame,0,6);
        System.arraycopy(mac,0,frame,6,6);
        Dhcp.put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        try{return out.send(frame)==frame.length;}catch(RuntimeException e){return false;}
    }
}
