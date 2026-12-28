package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.sum;
import static ru.treenota.netscan.Dhcp.word;

/** DNS A query on the active session. Android resolver is not used. */
final class DnsQuery {
    static byte[] packet(byte[] local,byte[] dns,int sport,int id,String host){
        byte[] name=encode(host);
        if(name==null || local==null || dns==null)return null;
        int dnsLen=12+name.length+4;
        byte[] ip=new byte[20+8+dnsLen];
        ip[0]=0x45;put(ip,2,ip.length);ip[8]=64;ip[9]=17;
        System.arraycopy(local,0,ip,12,4);System.arraycopy(dns,0,ip,16,4);
        put(ip,10,0);put(ip,10,~sum(ip,0,20,0)&0xffff);
        put(ip,20,sport);put(ip,22,53);put(ip,24,8+dnsLen);
        put(ip,28,id);put(ip,30,0x0100);put(ip,32,1); // RD, one question (network byte order)
        System.arraycopy(name,0,ip,40,name.length);
        put(ip,40+name.length,1);put(ip,42+name.length,1);
        int udp=sum(ip,20,ip.length-20,sum(ip,12,8,17+(ip.length-20)));
        put(ip,26,udp==0xffff?0xffff:~udp);
        return ip;
    }
    /** Returns null for a foreign or malformed datagram. A matching negative answer is actionable. */
    static final class Reply {
        final byte[] address;
        final String error;
        Reply(byte[] address,String error){this.address=address;this.error=error;}
    }
    static Reply answer(byte[] ip,int n,byte[] local,byte[] resolver,int sport,int id,String host){
        if(ip==null || n<40 || n>ip.length || (ip[0]&0xf0)!=0x40 || ip[9]!=17)return null;
        int ihl=(ip[0]&15)*4,end=word(ip,2),dns=ihl+8;
        if(ihl<20 || end>n || dns+12>end || (word(ip,6)&0x3fff)!=0)return null;
        if(!Arrays.equals(Arrays.copyOfRange(ip,12,16),resolver)
                || !Arrays.equals(Arrays.copyOfRange(ip,16,20),local))return null;
        int len=end-ihl;
        if(word(ip,ihl)!=53 || word(ip,ihl+2)!=sport || word(ip,ihl+4)!=len || word(ip,dns)!=id)return null;
        if(word(ip,ihl+6)!=0 && sum(ip,ihl,len,sum(ip,12,8,17+len))!=65535)return null;
        int flags=word(ip,dns+2);
        if((flags&0xf800)!=0x8000 || word(ip,dns+4)!=1)return null;
        byte[] name=encode(host);
        int at=dns+12;
        if(name==null || at+name.length+4>end)return null;
        for(byte b:name)if(Character.toLowerCase(b&255)!=Character.toLowerCase(ip[at++]&255))return null;
        if(word(ip,at)!=1 || word(ip,at+2)!=1)return null;
        at+=4;
        if((flags&512)!=0)return new Reply(null,"Ответ DNS обрезан");
        int code=flags&15;
        if(code!=0)return new Reply(null,code==3?"DNS не нашёл имя сервера":"Ошибка DNS · код "+code);
        int answers=word(ip,dns+6);
        for(int i=0;i<answers;i++){
            at=skip(ip,at,end);
            if(at<0 || at+10>end)return null;
            int type=word(ip,at),cls=word(ip,at+2),size=word(ip,at+8);
            at+=10;
            if(at+size>end)return null;
            if(type==1 && cls==1 && size==4)return new Reply(Arrays.copyOfRange(ip,at,at+4),"");
            at+=size;
        }
        return new Reply(null,"DNS не вернул адрес IPv4");
    }
    static byte[] encode(String host){
        if(!IperfCatalog.hostOk(host) || IperfCatalog.ipv4(host))return null;
        byte[] raw=host.trim().getBytes(StandardCharsets.US_ASCII);
        byte[] out=new byte[raw.length+2];
        int at=0,label=0;
        out[at++]=0;
        for(byte b:raw){
            if(b=='.'){
                if(label==0 || label>63)return null;
                out[at-label-1]=(byte)label;label=0;out[at++]=0;
            }else{out[at++]=b;label++;}
        }
        if(label==0 || label>63)return null;
        out[at-label-1]=(byte)label;
        out[at]=0;
        return Arrays.copyOf(out,at+1);
    }
    private static int skip(byte[] ip,int at,int end){
        int guard=0;
        while(at<end && guard++<64){
            int n=ip[at]&255;
            if(n==0)return at+1;
            if((n&0xc0)==0xc0)return at+2;
            at+=1+n;
        }
        return -1;
    }
}
