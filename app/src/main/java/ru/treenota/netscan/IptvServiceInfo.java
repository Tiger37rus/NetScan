package ru.treenota.netscan;

import java.util.BitSet;

/** Read-only metadata for the first non-network program in PAT section zero.
 * The short probe may finish without observing a complete table. */
final class IptvServiceInfo {
    enum Access {
        UNKNOWN("Недостаточно данных"), CLEAR("Без признаков шифрования"),
        FLAGGED("Есть признаки шифрования");
        final String text;
        Access(String text){this.text=text;}
    }

    private int transport=-1,program=-1,pmtPid=-1,version=-1;
    private final Section pat=new Section(0),pmt=new Section(2),sdt=new Section(0x42);
    private final IptvServiceNames names=new IptvServiceNames();
    String name(){return names.get(transport,program);}
    private final BitSet media=new BitSet(),sampled=new BitSet();
    private int clearPackets;
    private boolean flagged;

    Access access(){
        if(flagged)return Access.FLAGGED;
        return clearPackets>=16 && sampled.equals(media)?Access.CLEAR:Access.UNKNOWN;
    }
    String description(){
        return "Доступ MPEG-TS · "+access().text+(program<0?"":" · программа "+program);
    }

    void feed(byte[] data){
        int pos=IptvTs.mediaOffset(data);
        if(pos<0)return;
        for(;pos+188<=data.length;pos+=188)
            if(data[pos]==0x47)packet(data,pos);
    }

    void packet(byte[] b,int at){
        int pid=u16(b,at+1)&8191;
        if(pid==8191)return;
        Section section=pid==0?pat:pid==17?sdt:pid==pmtPid?pmt:null;
        if(section==null && !media.get(pid))return;
        int flags=b[at+3]&255,mode=(flags>>4)&3,sc=flags>>6;
        if((b[at+1]&128)!=0 || mode==0){
            if(section!=null)section.reset();
            return;
        }
        int p=at+4,end=at+188;
        if((mode&2)!=0){
            int len=b[p++]&255;
            if(section!=null && (p+len>=end && mode==3 || len>0 && (b[p]&128)!=0))section.reset();
            p+=len;
        }
        if((mode&1)==0 || p>=end)return;
        if(section!=null){
            if(sc!=0){section.reset();return;}
            section.put(b,p,end,(b[at+1]&64)!=0,flags&15);
        }else if(sc==2 || sc==3){
            flagged=true;
        }else if(sc==0){
            sampled.set(pid);
            if(clearPackets<16)clearPackets++;
        }
    }

    private void clearTracks(){
        media.clear();
        sampled.clear();
        version=-1;
        clearPackets=0;
        flagged=false;
    }

    private void table(byte[] b,int end){
        int id=u16(b,3);
        if(b[0]==0x42){names.accept(b,end,transport,program);return;}
        if(b[6]!=0)return;
        if(b[0]==0){
            if((end-8)%4!=0)return;
            int number=-1,pid=-1;
            for(int p=8;p+4<=end;p+=4){
                if(u16(b,p)==0)continue;
                number=u16(b,p);
                pid=u16(b,p+2)&8191;
                if(pid<16 || pid==8191)return;
                break;
            }
            if(transport!=id || program!=number || pmtPid!=pid){
                transport=id;program=number;pmtPid=pid;
                pmt.reset();
                clearTracks();
            }
            return;
        }
        if(id!=program || end<12 || b[7]!=0)return;
        int nextVersion=(b[5]>>1)&31;
        if(nextVersion==version)return;
        int p=12+(u16(b,10)&4095);
        BitSet tracks=new BitSet();
        while(p+5<=end){
            int pid=u16(b,p+1)&8191,next=p+5+(u16(b,p+3)&4095);
            if(next>end || pid<16 || pid==8191 || pid==pmtPid)return;
            String codec=IptvTs.codec(b[p]&255,b,p+5,next);
            if(codec!=null && !"частный поток".equals(codec))tracks.set(pid);
            p=next;
        }
        if(p!=end)return;
        clearTracks();
        media.or(tracks);
        version=nextVersion;
    }

    static int u16(byte[] b,int p){return ((b[p]&255)<<8)|(b[p+1]&255);}
    // PSI/SI uses non-reflected CRC-32/MPEG-2, including the transmitted CRC.
    static int crc(byte[] data,int size){
        int value=-1;
        for(int p=0;p<size;p++){
            value^=data[p]<<24;
            for(int i=0;i<8;i++)value=(value<<1)^(value<0?0x04c11db7:0);
        }
        return value;
    }

    /** At most one unfinished section per subscribed table PID. */
    private final class Section {
        final int type;
        private byte[] buf;
        private int size,total,cc=-1;
        Section(int type){this.type=type;}
        void reset(){size=total=0;cc=-1;}
        void put(byte[] b,int p,int end,boolean start,int counter){
            if(cc==counter)return;
            if(cc>=0 && counter!=((cc+1)&15))reset();
            cc=counter;
            if(!start){
                if(size>0)copy(b,p,end);
                return;
            }
            int next=p+1+(b[p]&255);
            if(size>0 && next<=end)copy(b,p+1,next);
            size=total=0;
            if(next<end)copy(b,next,end);
        }
        private void copy(byte[] b,int p,int end){
            if(buf==null)buf=new byte[1024];
            while(p<end){
                if(size==0 && (b[p]&255)==255)return;
                int n=Math.min(end-p,(size<3?3:total)-size);
                System.arraycopy(b,p,buf,size,n);
                size+=n;p+=n;
                if(size==3){
                    total=3+(u16(buf,1)&4095);
                    if(total<12 || total>buf.length){reset();return;}
                }
                if(size==total){
                    if((buf[0]&255)==type && (buf[1]&128)!=0 && (buf[5]&1)!=0
                        && crc(buf,size)==0)table(buf,size-4);
                    size=total=0;
                }
            }
        }
    }
}
