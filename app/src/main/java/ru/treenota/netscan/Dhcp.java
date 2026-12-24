package ru.treenota.netscan;

import java.security.SecureRandom;
import java.util.Arrays;

final class Dhcp implements EcmTrial.Input {
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private String result;
    Dhcp(EcmTrial.Input input,LanMarker.Output output){
        this.input=input;
        this.output=output;
    }

    static int word(byte[] b,int i){return (b[i]&255)*256+(b[i+1]&255);}
    static void put(byte[] b,int i,int value){
        b[i]=(byte)(value>>>8);
        b[i+1]=(byte)value;
    }
    static int sum(byte[] b,int i,int len,int seed){
        for(;len>=2;len-=2,i+=2)seed+=word(b,i);
        if(len==1)seed+=(b[i]&255)<<8;
        while(seed>65535)seed=(seed&65535)+(seed>>>16);
        return seed;
    }

    // Ethernet II, IPv4, UDP, 300-byte BOOTP/DHCP payload.
    static byte[] discover(){
        byte[] b=new byte[342];
        SecureRandom random=new SecureRandom();
        byte[] id=new byte[10];
        random.nextBytes(id);
        id[0]=(byte)((id[0]&252)|2);
        Arrays.fill(b,0,6,(byte)-1);
        System.arraycopy(id,0,b,6,6);
        put(b,12,0x0800);
        b[14]=0x45;
        put(b,16,b.length-14);
        b[22]=64;
        b[23]=17;
        Arrays.fill(b,30,34,(byte)-1);
        put(b,24,~sum(b,14,20,0));
        put(b,34,68);
        put(b,36,67);
        put(b,38,b.length-34);
        b[42]=1; b[43]=1; b[44]=6;
        System.arraycopy(id,6,b,46,4);
        put(b,52,0x8000);
        System.arraycopy(id,0,b,70,6);
        byte[] options={99,-126,83,99,53,1,1,55,3,1,3,6,-1};
        System.arraycopy(options,0,b,278,options.length);
        return b;
    }

    private static String ip(byte[] b,int i){
        return (b[i]&255)+"."+(b[i+1]&255)+"."+(b[i+2]&255)+"."+(b[i+3]&255);
    }

    static String offer(byte[] b,int n,byte[] request){
        if(n<286 || n>b.length || word(b,12)!=0x0800 || (b[14]&240)!=64)return null;
        int h=(b[14]&15)*4, u=14+h, p=u+8, end=14+word(b,16);
        if(h<20 || end>n || end<p+244 || b[23]!=17 || (word(b,20)&0xbfff)!=0 ||
           sum(b,14,h,0)!=65535 || word(b,u)!=67 || word(b,u+2)!=68 ||
           word(b,u+4)!=end-u)return null;
        if(word(b,u+6)!=0 && sum(b,u,end-u,sum(b,26,8,17+end-u))!=65535)return null;
        if(b[p]!=2 || b[p+1]!=1 || b[p+2]!=6 || (b[p+16]&255)>=224 ||
           b[p+16]==0 || b[p+16]==127)return null;
        for(int i=0;i<4;i++)
            if(b[p+4+i]!=request[46+i] || b[p+236+i]!=request[278+i])return null;
        for(int i=0;i<6;i++)if(b[p+28+i]!=request[6+i])return null;
        boolean type=false;
        String server=null,mask="—",gateway="—",dns="—";
        for(int i=p+240;i<end;){
            int tag=b[i++]&255;
            if(tag==0)continue;
            if(tag==255)return type && server!=null ?
                "DHCP ответил. Адрес предложен, аренда не запрошена.\nIP "+ip(b,p+16)+
                "\nМаска "+mask+"\nШлюз "+gateway+"\nDNS "+dns+"\nСервер "+server+"." : null;
            if(i>=end)return null;
            int len=b[i++]&255;
            if(i+len>end)return null;
            if(tag==53){
                if(type || len!=1 || b[i]!=2)return null;
                type=true;
            }else if(tag==54){
                if(server!=null || len!=4 || b[i]==0 || (b[i]&255)>=224)return null;
                server=ip(b,i);
            }else if(tag==1){
                if(len!=4)return null;
                mask=ip(b,i);
            }else if(tag==3 || tag==6){
                if(len==0 || len%4!=0)return null;
                if(tag==3)gateway=ip(b,i);
                else dns=ip(b,i)+(len>=8?", "+ip(b,i+4):"");
            }
            i+=len;
        }
        return null;
    }

    public int read(byte[] b,int timeout){
        byte[] request=discover();
        result="Не удалось отправить запрос по USB.";
        if(output.send(request)!=request.length)return -1;
        long start=System.nanoTime();
        result="Предложение DHCP не получено. Возможна ошибка чтения USB.";
        for(int k=0;k<1024;k++){
            int left=timeout-(int)((System.nanoTime()-start)/1000000);
            if(left<=0)break;
            int n=input.read(b,Math.min(left,500));
            if(n<=0)continue;
            String answer=offer(b,n,request);
            if(answer!=null){result=answer;return n;}
        }
        return 0;
    }
    public String summary(){return result;}
}
