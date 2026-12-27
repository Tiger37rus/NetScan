package ru.treenota.netscan;

/** IPv4 multicast address checks. Demo addresses are not stored as channels. */
final class IptvAddress {
    static boolean multicast(String text){
        byte[] ip=parse(text);
        if(ip==null)return false;
        int first=ip[0]&255;
        return first>=224 && first<=239;
    }
    static boolean port(int port){return port>=1 && port<=65535;}
    static byte[] parse(String text){
        if(text==null)return null;
        String[] parts=text.trim().split("\\.",-1);
        if(parts.length!=4)return null;
        byte[] ip=new byte[4];
        for(int i=0;i<4;i++){
            if(!parts[i].matches("0|[1-9][0-9]{0,2}"))return null;
            int value=Integer.parseInt(parts[i]);
            if(value>255)return null;
            ip[i]=(byte)value;
        }
        return ip;
    }
    static String text(byte[] ip){
        if(ip==null || ip.length!=4)return "";
        return (ip[0]&255)+"."+(ip[1]&255)+"."+(ip[2]&255)+"."+(ip[3]&255);
    }
    static byte[] mac(byte[] ip){
        byte[] mac=new byte[]{1,0,0x5e,0,0,0};
        if(ip!=null && ip.length==4){
            mac[3]=(byte)(ip[1]&0x7f);
            mac[4]=ip[2];
            mac[5]=ip[3];
        }
        return mac;
    }
}
