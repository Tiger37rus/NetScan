package ru.treenota.netscan;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** MPEG-TS continuity, PSI names and encryption flags. UDP loss is not inferred from CC errors. */
final class IptvTs {
    static final int SIZE=188, NULL=0x1fff;
    int packets,errors,payloadBytes;
    boolean seen,encrypted;
    final Set<String> videos=new LinkedHashSet<>();
    final Set<String> audios=new LinkedHashSet<>();
    private int syncMiss;
    private final Map<Integer,Integer> last=new HashMap<>();
    private final Map<Integer,Boolean> payload=new HashMap<>();
    void reset(){
        packets=errors=payloadBytes=syncMiss=0;
        seen=encrypted=false;
        videos.clear();
        audios.clear();
        last.clear();
        payload.clear();
    }
    int mediaOffset(byte[] udp){
        if(udp==null)return -1;
        if(udp.length>=SIZE && (udp[0]&255)==0x47)return 0;
        if(udp.length>=12+SIZE && (udp[0]&0xc0)==0x80 && (udp[12]&255)==0x47)return 12;
        return -1;
    }
    void feed(byte[] udp){
        int at=mediaOffset(udp);
        if(at<0)return;
        seen=true;
        while(at+SIZE<=udp.length){
            if((udp[at]&255)!=0x47){
                syncMiss++;
                at++;
                continue;
            }
            packet(udp,at);
            at+=SIZE;
        }
    }
    byte[] media(byte[] udp){
        int at=mediaOffset(udp);
        if(at<0)return new byte[0];
        int n=udp.length-at;
        n-=n%SIZE;
        if(n<=0)return new byte[0];
        byte[] out=new byte[n];
        System.arraycopy(udp,at,out,0,n);
        return out;
    }
    private void packet(byte[] udp,int at){
        packets++;
        payloadBytes+=SIZE;
        int pid=((udp[at+1]&0x1f)<<8)|(udp[at+2]&255);
        int flags=udp[at+3]&255;
        int scramble=(flags>>6)&3;
        int adapt=(flags>>4)&3;
        int cc=flags&15;
        if(scramble!=0)encrypted=true;
        if(pid==NULL || adapt==0)return;
        boolean hasPayload=adapt==1 || adapt==3;
        boolean discontinuity=false;
        if(adapt==2 || adapt==3){
            int len=udp[at+4]&255;
            if(len>0 && at+5<udp.length)discontinuity=(udp[at+5]&0x80)!=0;
        }
        if(pid==0 || pid==16 || hasPayload)psi(udp,at,pid,adapt,hasPayload);
        Integer previous=last.get(pid);
        Boolean hadPayload=payload.get(pid);
        if(previous!=null && !discontinuity){
            if(hasPayload){
                if(cc!=previous && cc!=((previous+1)&15))errors++;
            }else if(hadPayload!=null && hadPayload && cc!=previous){
                errors++;
            }else if((hadPayload==null || !hadPayload) && cc!=previous && cc!=((previous+1)&15)){
                errors++;
            }
        }
        last.put(pid,cc);
        payload.put(pid,hasPayload);
    }
    private void psi(byte[] udp,int at,int pid,int adapt,boolean hasPayload){
        if(!hasPayload)return;
        int off=at+4;
        if(adapt==3)off+=1+(udp[at+4]&255);
        if(off>=at+SIZE)return;
        if((udp[at+1]&0x40)!=0)off+=1+(udp[off]&255);
        if(off+8>=at+SIZE)return;
        if(pid==0)return;
        int table=udp[off]&255;
        if(table!=2)return;
        int section=((udp[off+1]&0x0f)<<8)|(udp[off+2]&255);
        int end=Math.min(at+SIZE,off+3+section-4);
        int p=off+12;
        while(p+5<=end){
            int type=udp[p]&255;
            int es=((udp[p+3]&0x0f)<<8)|(udp[p+4]&255);
            name(type);
            p+=5+es;
        }
    }
    String video(){return String.join(", ",videos);}
    String audio(){return String.join(", ",audios);}
    private void name(int type){
        if(type==0x01 || type==0x02)videos.add("MPEG-2 Video");
        else if(type==0x1b)videos.add("H.264 / AVC");
        else if(type==0x24)videos.add("H.265 / HEVC");
        else if(type==0x03 || type==0x04)audios.add("MPEG Audio");
        else if(type==0x0f)audios.add("AAC");
        else if(type==0x11)audios.add("AAC LATM");
        else if(type==0x81)audios.add("AC-3");
        else if(type==0x87)audios.add("E-AC-3");
    }
}
