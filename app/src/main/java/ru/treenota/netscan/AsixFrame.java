package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** USB bulk framing for AX88179B. Classic AX88179 uses a different layout. */
final class AsixFrame {
    static final int MAX_PACKET=512;
    static final long DROP=1L<<31, RX_OK=1L<<11;
    static final class Rx {
        final List<byte[]> frames;
        final String reason;
        final int bytes,count,offset,expected;
        final boolean ipAlign;
        Rx(List<byte[]> frames,String reason,int bytes,int count,int offset,int expected,boolean ipAlign){
            this.frames=frames;this.reason=reason;this.bytes=bytes;
            this.count=count;this.offset=offset;this.expected=expected;this.ipAlign=ipAlign;
        }
        boolean ok(){return reason==null;}
        String brief(){
            StringBuilder s=new StringBuilder("RX ");
            s.append(bytes).append(" Б · пакетов ").append(count)
                .append(" · hdr ").append(offset).append("/").append(expected);
            if(ipAlign)s.append(" · IPE");
            if(reason!=null)s.append(" · ").append(reason);
            else s.append(" · кадров ").append(frames.size());
            return s.toString();
        }
    }
    static byte[] transmit(byte[] ethernet,int length){
        if(ethernet==null || length<14 || length>ethernet.length || length>1514)return null;
        long desc=length & 0x1fffffL;
        desc|=((long)txChecksum(length))<<21;
        int pad=(length+8)%8;
        int padding=pad==0?0:8-pad;
        if(((length+8+padding)%MAX_PACKET)==0){
            padding+=8;
            desc|=1L<<28;
        }
        byte[] out=new byte[8+length+padding];
        put64(out,0,desc);
        System.arraycopy(ethernet,0,out,8,length);
        return out;
    }
    static int txChecksum(int length){
        return (length + (length>>>8) + ((length>>>16)&0x1f)) & 0x7f;
    }
    static List<byte[]> receive(byte[] usb,int length){
        return decode(usb,length).frames;
    }
    static Rx decode(byte[] usb,int length){
        List<byte[]> empty=List.of();
        if(usb==null || length<8 || length>usb.length)
            return new Rx(empty,"короткий USB-пакет",Math.max(length,0),0,-1,-1,false);
        long header=get64(usb,length-8);
        int count=(int)(header & 0x1fff);
        int offset=(int)((header>>>13) & 0x7ffff);
        int expected=length-(count+1)*8;
        if(count<=0)return new Rx(empty,"нет пакетов в заголовке",length,count,offset,expected,false);
        if(count>64)return new Rx(empty,"слишком много пакетов",length,count,offset,expected,false);
        if(offset<0 || offset>length-8)
            return new Rx(empty,"смещение метаданных вне пакета",length,count,offset,expected,false);
        if(offset!=expected && ((expected-offset)%16)!=0)
            return new Rx(empty,"смещение метаданных не совпало",length,count,offset,expected,false);
        Rx plain=parse(usb,length,count,offset,expected,false);
        Rx aligned=parse(usb,length,count,offset,expected,true);
        if(plain.ok() && plausible(plain.frames))return plain;
        if(aligned.ok() && plausible(aligned.frames))return aligned;
        if(plain.ok() && !plain.frames.isEmpty())return plain;
        if(aligned.ok() && !aligned.frames.isEmpty())return aligned;
        if(plain.ok())return plain;
        if(aligned.ok())return aligned;
        return plain;
    }
    static boolean plausible(List<byte[]> frames){
        if(frames==null || frames.isEmpty())return false;
        for(byte[] frame:frames){
            if(frame==null || frame.length<14)return false;
            int type=((frame[12]&255)<<8)|(frame[13]&255);
            if(!(type==0x0800 || type==0x0806 || type==0x86dd || type==0x8100 || (type>0 && type<=1500)))
                return false;
        }
        return true;
    }
    private static Rx parse(byte[] usb,int length,int count,int offset,int expected,boolean ipAlign){
        List<byte[]> frames=new ArrayList<>();
        int position=0;
        int dropped=0;
        for(int i=0;i<count;i++){
            int descAt=offset+i*8;
            if(descAt+8>length-8)return fail(length,count,offset,expected,ipAlign,"метаданные обрезаны");
            long desc=get64(usb,descAt);
            int raw=(int)((desc>>>16)&0x7fff);
            int pad=ipAlign?2:0;
            int size=raw-pad;
            int occupied=(size+pad+7)&~7;
            if(size<14 || occupied<=0)return fail(length,count,offset,expected,ipAlign,"длина кадра недопустима");
            if(position+occupied>offset)return fail(length,count,offset,expected,ipAlign,"кадр пересекает метаданные");
            boolean bad=(desc&DROP)!=0 || (desc&RX_OK)==0;
            if(bad)dropped++;
            else{
                byte[] frame=new byte[size];
                System.arraycopy(usb,position+pad,frame,0,size);
                frames.add(frame);
            }
            position+=occupied;
        }
        int gap=offset-position;
        if(gap<0 || (gap!=0 && (gap%8)!=0 && (gap%16)!=0))
            return fail(length,count,offset,expected,ipAlign,"кадры не стыкуются с метаданными");
        if(frames.isEmpty() && dropped>0)
            return new Rx(frames,"все кадры отброшены контроллером",length,count,offset,expected,ipAlign);
        return new Rx(frames,null,length,count,offset,expected,ipAlign);
    }
    private static Rx fail(int length,int count,int offset,int expected,boolean ipAlign,String reason){
        return new Rx(List.of(),reason,length,count,offset,expected,ipAlign);
    }
    static String trailerHex(byte[] usb,int length){
        if(usb==null || length<8 || length>usb.length)return "";
        return hex(usb,length-8,8);
    }
    static String descHex(byte[] usb,int length){
        Rx rx=decode(usb,length);
        if(rx.offset<0 || usb==null || rx.offset+8>length)return "";
        return hex(usb,rx.offset,8);
    }
    static String phy(int status){
        if(status==65535)return "Скорость недоступна";
        if((status&0x400)==0)return RtlLink.DOWN;
        int speed=new int[]{10,100,1000,0}[status>>>14];
        if(speed==0)return "Линк есть · скорость неизвестна";
        return speed+" Мбит/с · "+((status&0x2000)!=0?"Full Duplex":"Half Duplex");
    }
    static int chip(int status){return (status & 0xf0)>>4;}
    private static String hex(byte[] b,int at,int n){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<n;i++){
            if(i>0)s.append(' ');
            s.append(Probe.hex(b[at+i]&255,2));
        }
        return s.toString();
    }
    static void put64(byte[] b,int at,long value){
        for(int i=0;i<8;i++)b[at+i]=(byte)(value>>>(8*i));
    }
    static long get64(byte[] b,int at){
        long value=0;
        for(int i=0;i<8;i++)value|=(long)(b[at+i]&255)<<(8*i);
        return value;
    }
}
