package ru.treenota.netscan;

import java.util.Arrays;

/** Sends tool packets on the existing USB session. TUN is not used. */
final class SpeedPort {
    final byte[] local,dns,backup,gateway;
    final int mtu;
    final boolean ppp;
    final LanPath path;
    final LanMarker.Output output;
    final byte[] peer;
    final int sid;
    int usbOk,usbFail;
    long usbTx,usbRx,writeNs;
    SpeedPort(LanPath path,LanMarker.Output output){
        this.path=path;this.output=output;this.ppp=false;this.peer=null;this.sid=0;
        this.local=path.local;this.dns=firstDns(path.dns1,path.dns2);this.backup=path.dns2;this.gateway=path.gateway;this.mtu=path.mtu;
    }
    SpeedPort(LanMarker.Output output,byte[] peer,int sid,byte[] local,byte[] dns,byte[] backup,int mtu){
        this.path=null;this.output=output;this.ppp=true;this.peer=peer;this.sid=sid;
        this.local=local;this.dns=firstDns(dns,backup);this.backup=backup;this.gateway=new byte[4];
        this.mtu=mtu>=576 && mtu<=1500?mtu:1492;
    }
    String route(byte[] address,long now){
        if(ppp)return "PPPoE";
        byte[] hop=path.nextHop(address);
        if(hop==null)return "нет шлюза";
        return "ARP "+Dhcp.ip(hop,0)+(path.cached(hop,now)==null?" · ожидание":" · готов");
    }
    boolean send(byte[] ip,long now){
        if(ip==null || output==null || LinkHub.haltIo)return false;
        byte[] frame;
        if(ppp)frame=PppWrap.session(peer,sid,ip,ip.length,mtu);
        else{
            frame=path.wrap(ip,ip.length,now);
            if(frame==null && ip.length>=20){
                byte[] hop=path.nextHop(Arrays.copyOfRange(ip,16,20));
                if(hop!=null && path.cached(hop,now)==null){
                    byte[] arp=path.arp(hop,false,null);
                    try{output.send(arp);}catch(RuntimeException ignored){}
                }
                return false;
            }
        }
        if(frame==null)return false;
        boolean ok=false;
        long before=System.nanoTime();
        try{ok=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
        finally{writeNs+=System.nanoTime()-before;}
        if(ok){usbOk++;usbTx+=frame.length;}
        else usbFail++;
        return ok;
    }
    void received(int n){if(n>0)usbRx+=n;}
    static byte[] firstDns(byte[] a,byte[] b){
        if(Ipcp.valid(a))return a;
        if(Ipcp.valid(b))return b;
        return new byte[4];
    }
    static byte[] parseDns(String text){
        if(text==null || text.isEmpty())return new byte[4];
        return LanPath.parse(text.split(",")[0].trim());
    }
}
