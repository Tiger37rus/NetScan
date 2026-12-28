package ru.treenota.netscan;

import java.util.Arrays;

/** Ethernet, IPv4 and UDP fields for one IPTV frame. Filtering stays on destination address and port. */
final class IptvParse {
    static final class Udp {
        final byte[] src,dst;
        final int srcPort,dstPort,payload,bytes;
        Udp(byte[] src,byte[] dst,int srcPort,int dstPort,int payload,int bytes){
            this.src=src;this.dst=dst;this.srcPort=srcPort;this.dstPort=dstPort;
            this.payload=payload;this.bytes=bytes;
        }
        String key(){
            return IptvAddress.text(src)+":"+srcPort+" → "+IptvAddress.text(dst)+":"+dstPort;
        }
    }
    static boolean vlan(byte[] frame,int n){
        if(frame==null || n<14)return false;
        int type=Dhcp.word(frame,12);
        return type==0x8100 || type==0x88a8;
    }
    static boolean multicastMac(byte[] frame,int n){
        return frame!=null && n>=1 && (frame[0]&1)!=0;
    }
    static byte[] ipv4(byte[] frame,int n){
        if(frame==null || n<34 || Dhcp.word(frame,12)!=0x0800)return null;
        int total=Dhcp.word(frame,16);
        int ihl=(frame[14]&15)*4;
        if(total<20 || ihl<20 || ihl>total || 14+total>n)return null;
        if((frame[14]&0xf0)!=0x40)return null;
        return Arrays.copyOfRange(frame,14,14+total);
    }
    static Udp udp(byte[] ip,int n){
        if(ip==null || n<28 || (ip[0]&0xf0)!=0x40 || ip[9]!=17)return null;
        int ihl=(ip[0]&15)*4;
        if(ihl<20 || ihl+8>n)return null;
        int srcPort=Dhcp.word(ip,ihl);
        int dstPort=Dhcp.word(ip,ihl+2);
        int udpLen=Dhcp.word(ip,ihl+4);
        int end=Math.min(n,ihl+Math.max(udpLen,8));
        int payload=Math.max(0,end-ihl-8);
        return new Udp(Arrays.copyOfRange(ip,12,16),Arrays.copyOfRange(ip,16,20),srcPort,dstPort,payload,n);
    }
    static String mismatch(Udp udp,IptvChannel channel){
        if(udp==null || channel==null)return "кадр не разобран";
        boolean address=Arrays.equals(udp.dst,IptvAddress.parse(channel.group));
        boolean port=udp.dstPort==channel.port;
        if(address && port && !channel.source.isEmpty() && !Arrays.equals(udp.src,IptvAddress.parse(channel.source)))
            return "адрес источника не совпал";
        if(address && port)return "";
        if(!address && !port)return "адрес и порт назначения не совпали";
        if(!address)return "адрес назначения не совпал";
        return "порт назначения не совпал";
    }
}
