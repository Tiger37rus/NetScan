package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** USB bulk framing for ASIX AX88179 family. Classic and AX179A layouts differ. */
final class AsixFrame {
    static final int MAX_PACKET=512;
    static final long DROP=1L<<31, RX_OK=1L<<11;
    static final int CRC_ERR=1<<29, DROP_ERR=1<<31;
    static final class Rx {
        final List<byte[]> frames;
        final String reason,layout;
        final int bytes,count,offset,expected;
        final boolean ipAlign;
        Rx(List<byte[]> frames,String reason,int bytes,int count,int offset,int expected,boolean ipAlign){
            this(frames,reason,bytes,count,offset,expected,ipAlign,"");
        }
        Rx(List<byte[]> frames,String reason,int bytes,int count,int offset,int expected,boolean ipAlign,String layout){
            this.frames=frames;this.reason=reason;this.bytes=bytes;
            this.count=count;this.offset=offset;this.expected=expected;this.ipAlign=ipAlign;
            this.layout=layout==null?"":layout;
        }
        boolean ok(){return reason==null;}
        String brief(){
            StringBuilder s=new StringBuilder("RX ");
            s.append(bytes).append(" Б · пакетов ").append(count)
                .append(" · hdr ").append(offset).append("/").append(expected);
            if(!layout.isEmpty())s.append(" · ").append(layout);
            if(ipAlign)s.append(" · pad2");
            if(reason!=null)s.append(" · ").append(reason);
            else s.append(" · кадров ").append(frames.size());
            return s.toString();
        }
    }
    static byte[] transmit(byte[] ethernet,int length){
        if(ethernet==null || length<14 || length>ethernet.length || length>1514)return null;
        int padding=0;
        int flags=0;
        if(((length+8)%MAX_PACKET)==0){
            padding=4;
            flags=0x80008000;
        }
        byte[] out=new byte[8+length+padding];
        put32(out,0,length);
        put32(out,4,flags);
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
        if(usb==null || length<4 || length>usb.length)
            return new Rx(empty,"короткий USB-пакет",Math.max(length,0),0,-1,-1,false);
        Rx classic=decodeClassic(usb,length);
        Rx ax179a=length>=8?decode179a(usb,length):new Rx(empty,"короткий USB-пакет",length,0,-1,-1,false,"AX179A");
        if(classic.ok() && plausible(classic.frames))return classic;
        if(ax179a.ok() && plausible(ax179a.frames))return ax179a;
        if(classic.ok() && !classic.frames.isEmpty())return classic;
        if(ax179a.ok() && !ax179a.frames.isEmpty())return ax179a;
        if(classic.count>0)return classic;
        if(ax179a.count>0)return ax179a;
        return classic.reason!=null?classic:ax179a;
    }
    static Rx decodeClassic(byte[] usb,int length){
        int header=get32(usb,length-4);
        int count=header & 0xffff;
        int offset=(header>>>16) & 0xffff;
        int expected=length-4;
        if(count<=0)return new Rx(List.of(),"нет пакетов в заголовке",length,count,offset,expected,false,"classic");
        if(count>128)return new Rx(List.of(),"слишком много пакетов",length,count,offset,expected,false,"classic");
        if(offset<0 || offset>length-4)
            return new Rx(List.of(),"смещение метаданных вне пакета",length,count,offset,expected,false,"classic");
        if(count*4+offset>length-4)
            return new Rx(List.of(),"метаданные обрезаны",length,count,offset,expected,false,"classic");
        List<byte[]> frames=new ArrayList<>();
        int position=0;
        int dropped=0;
        boolean padded=false;
        for(int i=0;i<count;i++){
            int desc=get32(usb,offset+i*4);
            int raw=(desc>>>16)&0x1fff;
            if(raw==0)continue;
            int pad=alignPad(usb,position,raw,offset);
            int size=raw-pad;
            int occupied=(raw+7)&~7;
            if(size<14 || occupied<=0)
                return new Rx(List.of(),"длина кадра недопустима",length,count,offset,expected,pad==2,"classic");
            if(position+occupied>offset)
                return new Rx(List.of(),"кадр пересекает метаданные",length,count,offset,expected,pad==2,"classic");
            boolean bad=(desc&CRC_ERR)!=0 || (desc&DROP_ERR)!=0;
            if(bad)dropped++;
            else{
                byte[] frame=new byte[size];
                System.arraycopy(usb,position+pad,frame,0,size);
                frames.add(frame);
                if(pad==2)padded=true;
            }
            position+=occupied;
        }
        if(frames.isEmpty() && dropped>0)
            return new Rx(frames,"все кадры отброшены контроллером",length,count,offset,expected,padded,"classic");
        if(frames.isEmpty())
            return new Rx(frames,"нет кадров Ethernet",length,count,offset,expected,padded,"classic");
        return new Rx(frames,null,length,count,offset,expected,padded,"classic");
    }
    static Rx decode179a(byte[] usb,int length){
        List<byte[]> empty=List.of();
        long header=get64(usb,length-8);
        int count=(int)(header & 0x1fff);
        int offset=(int)((header>>>13) & 0x7ffff);
        int expected=length-(count+1)*8;
        if(count<=0)return new Rx(empty,"нет пакетов в заголовке",length,count,offset,expected,false,"AX179A");
        if(count>64)return new Rx(empty,"слишком много пакетов",length,count,offset,expected,false,"AX179A");
        if(offset<0 || offset>length-8)
            return new Rx(empty,"смещение метаданных вне пакета",length,count,offset,expected,false,"AX179A");
        if(offset!=expected && ((expected-offset)%16)!=0)
            return new Rx(empty,"смещение метаданных не совпало",length,count,offset,expected,false,"AX179A");
        Rx plain=parse179a(usb,length,count,offset,expected,false);
        Rx aligned=parse179a(usb,length,count,offset,expected,true);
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
    static String kind(byte[] frame){
        if(frame==null || frame.length<14)return "short";
        int type=((frame[12]&255)<<8)|(frame[13]&255);
        if(type==0x0806)return "ARP";
        if(type==0x86dd)return "IPv6";
        if(type==0x8863)return "PPPoE-Discovery";
        if(type==0x8864)return "PPPoE-Session";
        if(type==0x0800){
            if(frame.length>=36 && (frame[14]&0xf0)==0x40 && (frame[23]&255)==17){
                int ihl=(frame[14]&15)*4;
                int udp=14+ihl;
                if(udp+4<=frame.length){
                    int src=((frame[udp]&255)<<8)|(frame[udp+1]&255);
                    int dst=((frame[udp+2]&255)<<8)|(frame[udp+3]&255);
                    if((src==67 && dst==68) || (src==68 && dst==67))return "DHCP";
                }
            }
            return "IPv4";
        }
        return "other";
    }
    private static int alignPad(byte[] usb,int position,int raw,int offset){
        if(position+14<=offset && plausibleOne(usb,position,Math.min(raw,offset-position)))return 0;
        if(raw>=16 && position+16<=offset && plausibleOne(usb,position+2,Math.min(raw-2,offset-position-2)))return 2;
        return 0;
    }
    private static boolean plausibleOne(byte[] usb,int at,int size){
        if(usb==null || size<14 || at<0 || at+14>usb.length)return false;
        int type=((usb[at+12]&255)<<8)|(usb[at+13]&255);
        return type==0x0800 || type==0x0806 || type==0x86dd || type==0x8100 || (type>0 && type<=1500);
    }
    private static Rx parse179a(byte[] usb,int length,int count,int offset,int expected,boolean ipAlign){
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
            return new Rx(frames,"все кадры отброшены контроллером",length,count,offset,expected,ipAlign,"AX179A");
        return new Rx(frames,null,length,count,offset,expected,ipAlign,"AX179A");
    }
    private static Rx fail(int length,int count,int offset,int expected,boolean ipAlign,String reason){
        return new Rx(List.of(),reason,length,count,offset,expected,ipAlign,"AX179A");
    }
    static String txHeaderHex(byte[] usb){
        if(usb==null || usb.length<8)return "";
        return hex(usb,0,8);
    }
    static String trailerHex(byte[] usb,int length){
        if(usb==null || length<8 || length>usb.length)return "";
        return hex(usb,length-8,8);
    }
    static String tail4Hex(byte[] usb,int length){
        if(usb==null || length<4 || length>usb.length)return "";
        return hex(usb,length-4,4);
    }
    static String descHex(byte[] usb,int length){
        Rx rx=decode(usb,length);
        if(rx.offset<0 || usb==null)return "";
        int n="classic".equals(rx.layout)?4:8;
        if(rx.offset+n>length)return "";
        return hex(usb,rx.offset,n);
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
    static void put32(byte[] b,int at,int value){
        for(int i=0;i<4;i++)b[at+i]=(byte)(value>>>(8*i));
    }
    static int get32(byte[] b,int at){
        int value=0;
        for(int i=0;i<4;i++)value|=(b[at+i]&255)<<(8*i);
        return value;
    }
}
