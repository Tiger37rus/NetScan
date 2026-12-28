package ru.treenota.netscan;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** MPEG-TS continuity, PAT/PMT names and encryption flags. UDP loss is not inferred from CC errors. */
final class IptvTs {
    static final int SIZE=188, NULL=0x1fff;
    int packets,errors,payloadBytes,damaged;
    boolean seen,encrypted;
    IptvServiceInfo service=new IptvServiceInfo();
    final Set<String> videos=new LinkedHashSet<>();
    final Set<String> audios=new LinkedHashSet<>();
    final Set<String> programVideos=new LinkedHashSet<>();
    final Set<String> programAudios=new LinkedHashSet<>();
    private int syncMiss,program=-1;
    private final Map<Integer,Integer> last=new HashMap<>();
    private final Map<Integer,Boolean> payload=new HashMap<>();
    private final Map<Integer,Integer> programs=new HashMap<>();
    private final Set<Integer> pmtPids=new HashSet<>();
    void reset(){
        packets=errors=payloadBytes=syncMiss=damaged=0;
        seen=encrypted=false;
        service=new IptvServiceInfo();
        program=-1;
        videos.clear();
        audios.clear();
        programVideos.clear();
        programAudios.clear();
        last.clear();
        payload.clear();
        programs.clear();
        pmtPids.clear();
    }
    static int mediaOffset(byte[] udp){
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
        service.packet(udp,at);
        int adapt=(flags>>4)&3;
        int cc=flags&15;
        encrypted=service.access()==IptvServiceInfo.Access.FLAGGED;
        if(pid==NULL)return;
        if((udp[at+1]&128)!=0 || adapt==0 || (adapt==3 && (udp[at+4]&255)>182)){
            damaged++;
            last.remove(pid);
            payload.remove(pid);
            return;
        }
        boolean hasPayload=adapt==1 || adapt==3;
        boolean discontinuity=false;
        if(adapt==2 || adapt==3){
            int len=udp[at+4]&255;
            if(len>0 && at+5<udp.length)discontinuity=(udp[at+5]&0x80)!=0;
        }
        if(hasPayload)psi(udp,at,pid,adapt);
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
    private void psi(byte[] udp,int at,int pid,int adapt){
        int off=at+4;
        if(adapt==3)off+=1+(udp[at+4]&255);
        if(off>=at+SIZE)return;
        if((udp[at+1]&0x40)!=0)off+=1+(udp[off]&255);
        if(off+8>=at+SIZE || (udp[at+1]&0xc0)!=0x40 || (udp[at+3]&0xc0)!=0)return;
        int table=udp[off]&255;
        int section=((udp[off+1]&0x0f)<<8)|(udp[off+2]&255);
        int end=Math.min(at+SIZE,off+3+section-4);
        if(pid==0 && table==0){
            pat(udp,off,end);
            return;
        }
        if(table!=2 || !pmtPids.contains(pid) || off+12>end)return;
        pmt(udp,off,end,pid);
    }
    private void pat(byte[] udp,int off,int end){
        int p=off+8;
        while(p+4<=end){
            int number=((udp[p]&255)<<8)|(udp[p+1]&255);
            int pid=((udp[p+2]&0x1f)<<8)|(udp[p+3]&255);
            if(number!=0){
                programs.put(pid,number);
                pmtPids.add(pid);
                if(program<0)program=number;
            }
            p+=4;
        }
    }
    private void pmt(byte[] udp,int off,int end,int pid){
        int number=((udp[off+3]&255)<<8)|(udp[off+4]&255);
        int info=((udp[off+10]&0x0f)<<8)|(udp[off+11]&255);
        int p=off+12+info;
        Integer mapped=programs.get(pid);
        boolean selected=program<0 || (mapped!=null && mapped==program);
        if(program<0)program=mapped!=null?mapped:number;
        while(p+5<=end){
            int type=udp[p]&255;
            int es=((udp[p+3]&0x0f)<<8)|(udp[p+4]&255);
            String codec=codec(type,udp,p+5,Math.min(end,p+5+es));
            if(codec!=null){
                if(video(codec)){
                    videos.add(codec);
                    if(selected)programVideos.add(codec);
                }else{
                    audios.add(codec);
                    if(selected)programAudios.add(codec);
                }
            }
            p+=5+es;
        }
    }
    String video(){return String.join(", ",programVideos.isEmpty()?videos:programVideos);}
    String audio(){return String.join(", ",programAudios.isEmpty()?audios:programAudios);}
    String allVideo(){return String.join(", ",videos);}
    String allAudio(){return String.join(", ",audios);}
    private static boolean video(String codec){
        return codec.contains("Video") || codec.contains("AVC") || codec.contains("HEVC");
    }
    static String codec(int type,byte[] data,int from,int to){
        if(type==0x01 || type==0x02)return "MPEG-2 Video";
        if(type==0x1b)return "H.264 / AVC";
        if(type==0x24)return "H.265 / HEVC";
        if(type==0x03 || type==0x04)return "MPEG Audio";
        if(type==0x0f)return "AAC";
        if(type==0x11)return "AAC LATM";
        if(type==0x81)return "AC-3";
        if(type==0x87)return "E-AC-3";
        if(type!=0x05 && type!=0x06)return null;
        int p=from;
        while(p+2<=to){
            int tag=data[p]&255;
            int len=data[p+1]&255;
            if(p+2+len>to)break;
            if(tag==0x6a)return "AC-3";
            if(tag==0x7a)return "E-AC-3";
            if(tag==0x7b)return "DTS";
            if(tag==0x05 && len>=4){
                String id=new String(data,p+2,4);
                if(id.equals("AC-3"))return "AC-3";
                if(id.equals("EAC3"))return "E-AC-3";
                if(id.equals("HEVC"))return "H.265 / HEVC";
            }
            p+=2+len;
        }
        return "частный поток";
    }
}
