package ru.treenota.netscan;

/** TUN addressing that keeps Android traffic inside NetScan. */
final class RoutePlan {
    final String address,dns1,dns2;
    final int prefix,mtu;
    final boolean captureIpv4,captureIpv6,dropIpv6;
    RoutePlan(String address,int prefix,int mtu,String dns1,String dns2){
        this.address=address;this.prefix=prefix;this.mtu=mtu;
        this.dns1=dns1;this.dns2=dns2;
        this.captureIpv4=true;this.captureIpv6=true;this.dropIpv6=true;
    }
    static RoutePlan dhcp(String address,int prefix,int mtu,String dns1,String dns2){
        int size=mtu>=576 && mtu<=1500?mtu:1500;
        int bits=prefix>0 && prefix<=32?prefix:32;
        return new RoutePlan(address,bits,size,dns1==null?"":dns1,dns2==null?"":dns2);
    }
    static RoutePlan from(Ipcp ip,int mtu){
        int size=mtu>=128 && mtu<=1492?mtu:1492;
        String dns1=Ipcp.valid(ip.dns1)?Ipcp.ip(ip.dns1):"";
        String dns2=Ipcp.valid(ip.dns2)?Ipcp.ip(ip.dns2):"";
        return new RoutePlan(Ipcp.ip(ip.local),32,size,dns1,dns2);
    }
    boolean allows(byte[] packet,int n){
        if(packet==null || n<20)return false;
        if(PppWrap.ipv6(packet,n))return !dropIpv6;
        return (packet[0]&0xf0)==0x40 && n<=mtu;
    }
}
