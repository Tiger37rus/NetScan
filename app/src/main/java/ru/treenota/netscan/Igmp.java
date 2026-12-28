package ru.treenota.netscan;

import java.util.Arrays;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.sum;
import static ru.treenota.netscan.Dhcp.word;

/** IGMPv2 membership and an IGMPv3 report builder. Seen versions come only from received packets. */
final class Igmp {
    static final int QUERY=0x11, V2_REPORT=0x16, LEAVE=0x17, V3_REPORT=0x22;
    static byte[] v2(byte[] local,byte[] group,boolean leave){
        return packet(local,group,leave?LEAVE:V2_REPORT,group);
    }
    static byte[] v3(byte[] local,byte[] group,byte[] source){
        return v3Record(local,group,source,source==null?4:5);
    }
    static byte[] v3Record(byte[] local,byte[] group,byte[] source,int record){
        byte[] body=new byte[source==null?16:20];
        body[0]=(byte)V3_REPORT;
        put(body,6,1);
        body[8]=(byte)record;
        put(body,10,source==null?0:1);
        System.arraycopy(group,0,body,12,4);
        if(source!=null)System.arraycopy(source,0,body,16,4);
        put(body,2,~sum(body,0,body.length,0));
        return wrap(local,new byte[]{(byte)224,0,0,22},body);
    }
    static int type(byte[] ip,int n){
        if(ip==null || n>ip.length || n<28 || (ip[0]&0xf0)!=0x40 || ip[9]!=2)return 0;
        int ihl=(ip[0]&15)*4;
        if(ihl<20 || ihl+8>n)return 0;
        return ip[ihl]&255;
    }
    static String queryVersion(byte[] ip,int n){
        if(type(ip,n)!=QUERY)return "";
        int ihl=(ip[0]&15)*4;
        return n-ihl>=12?"IGMPv3":"IGMPv2";
    }
    static String version(int type){
        if(type==QUERY)return "запрос IGMP";
        if(type==V2_REPORT)return "IGMPv2";
        if(type==LEAVE)return "IGMPv2 leave";
        if(type==V3_REPORT)return "IGMPv3";
        if(type==0x12)return "IGMPv1";
        return "";
    }
    private static byte[] packet(byte[] local,byte[] group,int type,byte[] target){
        byte[] body=new byte[8];
        body[0]=(byte)type;
        body[1]=0;
        System.arraycopy(target,0,body,4,4);
        put(body,2,~sum(body,0,8,0));
        return wrap(local,group,body);
    }
    private static byte[] wrap(byte[] local,byte[] group,byte[] body){
        byte[] ip=new byte[24+body.length];
        ip[0]=0x46;put(ip,2,ip.length);ip[8]=1;ip[9]=2;
        System.arraycopy(local,0,ip,12,4);
        System.arraycopy((body[0]&255)==LEAVE?new byte[]{(byte)224,0,0,2}:group,0,ip,16,4);
        ip[20]=(byte)0x94;ip[21]=4;
        put(ip,10,~sum(ip,0,24,0));
        System.arraycopy(body,0,ip,24,body.length);
        return ip;
    }
    static boolean asks(byte[] ip,int n,byte[] group){
        int kind=type(ip,n);
        if(kind!=QUERY)return false;
        int ihl=(ip[0]&15)*4;
        byte[] target=Arrays.copyOfRange(ip,ihl+4,ihl+8);
        return word(target,0)==0 && word(target,2)==0 || Arrays.equals(target,group);
    }
}
