package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** USB bulk framing for AX88179B. Classic AX88179 uses a different layout. */
final class AsixFrame {
    static final int MAX_PACKET=512;
    static final long DROP=1L<<31, RX_OK=1L<<11;
    static byte[] transmit(byte[] ethernet,int length){
        if(ethernet==null || length<14 || length>ethernet.length || length>1514)return null;
        long desc=length & 0x1fffffL;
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
    static List<byte[]> receive(byte[] usb,int length){
        List<byte[]> frames=new ArrayList<>();
        if(usb==null || length<8 || length>usb.length)return frames;
        long header=get64(usb,length-8);
        int count=(int)(header & 0x1fff);
        int offset=(int)((header & 0xffffe000L)>>>13);
        int body=length-8;
        if(count<=0 || count>64 || offset<0 || offset!=body-count*8)return frames;
        int position=0;
        for(int i=0;i<count;i++){
            long desc=get64(usb,offset+i*8);
            int size=(int)((desc & 0x7fff0000L)>>16);
            int padded=(size+7)&~7;
            position+=padded;
            if(position>offset || (i==count-1 && position!=offset)){frames.clear();return frames;}
            boolean bad=(desc & DROP)!=0 || (desc & RX_OK)==0 || size<14;
            if(!bad){
                byte[] frame=new byte[size];
                System.arraycopy(usb,position-padded,frame,0,size);
                frames.add(frame);
            }
        }
        return frames;
    }
    static String phy(int status){
        if(status==65535)return "Скорость недоступна";
        if((status&0x400)==0)return RtlLink.DOWN;
        int speed=new int[]{10,100,1000,0}[status>>>14];
        if(speed==0)return "Линк есть · скорость неизвестна";
        return speed+" Мбит/с · "+((status&0x2000)!=0?"Full Duplex":"Half Duplex");
    }
    static int chip(int status){return (status & 0xf0)>>4;}
    private static void put64(byte[] b,int at,long value){
        for(int i=0;i<8;i++)b[at+i]=(byte)(value>>>(8*i));
    }
    private static long get64(byte[] b,int at){
        long value=0;
        for(int i=0;i<8;i++)value|=(long)(b[at+i]&255)<<(8*i);
        return value;
    }
}
