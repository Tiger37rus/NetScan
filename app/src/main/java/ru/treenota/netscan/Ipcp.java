package ru.treenota.netscan;

import java.util.Arrays;
import java.io.ByteArrayOutputStream;
import static ru.treenota.netscan.Dhcp.*;

// RFC 1332 and RFC 1877. IPCP negotiates two independent endpoints.
final class Ipcp {
    int id=1;
    boolean ours,theirs;
    byte[] local=new byte[4],remote,dns1=new byte[4],dns2=new byte[4];
    String failure;
    static String ip(byte[] a){
        if(a==null || a[0]==0)return "—";
        return (a[0]&255)+"."+(a[1]&255)+"."+(a[2]&255)+"."+(a[3]&255);
    }
    static boolean valid(byte[] a){return a!=null && a[0]!=0 && a[0]!=127 && (a[0]&255)<224;}
    static void option(ByteArrayOutputStream b,int type,byte[] addr){
        if(addr!=null){b.write(type);b.write(6);b.write(addr,0,4);}
    }
    byte[] request(){
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        option(b,3,local);option(b,129,dns1);option(b,131,dns2);
        return b.toByteArray();
    }
    // Return response code for peer request. Reject only unsupported options.
    byte[] response;
    int peer(byte[] data){
        ByteArrayOutputStream reject=new ByteArrayOutputStream();
        byte[] address=null;
        for(int i=0;i<data.length;){
            if(i+2>data.length)return 0;
            int len=data[i+1]&255;
            if(len<2 || i+len>data.length)return 0;
            if(data[i]==3 && len==6 && address==null){
                address=Arrays.copyOfRange(data,i+2,i+6);
                if(!valid(address))reject.write(data,i,len);
            }else reject.write(data,i,len);
            i+=len;
        }
        theirs=reject.size()==0;
        response=theirs?data:reject.toByteArray();
        remote=theirs?address:null;
        return theirs?2:4;
    }
    void reply(int code,int identifier,byte[] data){
        if(ours || identifier!=id)return;
        if(code==2){
            if(Arrays.equals(data,request()) && valid(local))ours=true;
            return;
        }
        if((code!=3 && code!=4) || data.length==0 || data.length%6!=0)return;
        byte[] ip=local,d1=dns1,d2=dns2;
        boolean[] seen=new boolean[256];
        for(int i=0;i<data.length;i+=6){
            int type=data[i]&255;
            if(data[i+1]!=6 || seen[type])return;
            seen[type]=true;
            byte[] old=type==3?local:type==129?dns1:type==131?dns2:null;
            if(old==null)return;
            byte[] a=Arrays.copyOfRange(data,i+2,i+6);
            if(code==4 && !Arrays.equals(a,old))return;
            if(type==3){
                if(code==4 || !valid(a)){failure="Провайдер не согласовал IPv4.";return;}
                ip=a;
            }else{
                if(code==4 || !valid(a))a=null;
                if(type==129)d1=a;else d2=a;
            }
        }
        local=ip;dns1=d1;dns2=d2;
        if(++id>8)failure="IPCP не удалось согласовать.";
    }
    boolean open(){return ours && theirs && failure==null;}
    String report(){return "IPv4 · "+ip(local)+"\nУзел PPP · "+ip(remote)+"\nDNS · "+ip(dns1)+(valid(dns2)?", "+ip(dns2):"");}
}
