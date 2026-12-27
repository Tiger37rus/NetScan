package ru.treenota.netscan;

/** Full DHCP internet uses the existing stack. Classic AX88179 is a separate revision. */
final class DhcpInternet {
    static boolean rtl(int vendor,int product){
        return vendor==0x0BDA && product==0x8153;
    }
    static boolean classic(int vendor,int product,String revision){
        return vendor==0x0B95 && product==0x1790 && "0100".equals(revision);
    }
    static boolean ax88179b(int vendor,int product,String revision){
        return vendor==0x0B95 && product==0x1790 && "0200".equals(revision);
    }
    static boolean forward(int vendor,int product,boolean internet){
        return rtl(vendor,product) && internet;
    }
    static boolean routeReady(byte[] gateway,byte[] mask){
        return gateway!=null && gateway.length==4 && mask!=null && mask.length==4 && LanPath.prefix(mask)>0;
    }
    static boolean dnsReady(String dns){
        return dns!=null && !dns.isEmpty() && !dns.startsWith("не предоставлен") && !dns.startsWith("0.0.0.0");
    }
    static String status(boolean lease,boolean vpn,boolean confirmed,boolean dns){
        if(!lease)return "Аренда не получена";
        if(!vpn)return "Аренда получена. VPN не запущен";
        if(!dns)return "Аренда получена. DNS не получен. Интернет не подтверждён";
        if(confirmed)return "Интернет подтверждён";
        return "Аренда получена. Передача включена. Интернет не подтверждён";
    }
}
