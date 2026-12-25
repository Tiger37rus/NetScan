package ru.treenota.netscan;

import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;

/** Encapsulates IPv4 packets into an existing PPPoE session. */
final class PppWrap {
    static byte[] session(byte[] peer,int sid,byte[] ip,int n,int mtu){
        if(peer==null || peer.length<12 || ip==null || n<20 || n>ip.length)return null;
        if((ip[0]&0xf0)!=0x40)return null;
        int total=word(ip,2);
        if(total<20 || total>n)return null;
        if(mtu>0 && total>mtu)return null;
        byte[] frame=new byte[Math.max(60,22+total)];
        System.arraycopy(peer,0,frame,0,12);
        put(frame,12,0x8864);frame[14]=0x11;put(frame,16,sid);
        put(frame,18,2+total);put(frame,20,0x0021);
        System.arraycopy(ip,0,frame,22,total);
        return frame;
    }
    static int ipv4(byte[] frame,int n,byte[] peer,int sid,byte[] out){
        if(frame==null || peer==null || out==null || n<42)return -1;
        if(!PppoeTrial.peer(frame,n,peer) || word(frame,16)!=sid)return -1;
        if(word(frame,12)!=0x8864 || frame[15]!=0 || word(frame,20)!=0x0021)return -1;
        int total=word(frame,24);
        if((frame[22]&0xf0)!=0x40 || total<20 || 22+total>n || total>out.length)return -1;
        System.arraycopy(frame,22,out,0,total);
        return total;
    }
    static boolean ipv6(byte[] packet,int n){
        return packet!=null && n>=1 && (packet[0]&0xf0)==0x60;
    }
}
