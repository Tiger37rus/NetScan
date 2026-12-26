package ru.treenota.netscan;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class AsixFrameTest {
    @Test public void revisionIsNotShared(){
        assertTrue(AsixPort.revision("0200"));
        assertFalse(AsixPort.revision("0100"));
        assertEquals(6,AsixFrame.chip(0x60));
        assertEquals(4,AsixFrame.chip(0x40));
    }
    @Test public void transmitAddsDescriptor(){
        byte[] eth=new byte[64];
        eth[12]=8;eth[13]=0;
        byte[] usb=AsixFrame.transmit(eth,64);
        assertEquals(72,usb.length);
        assertEquals(64,usb[0]&255);
        assertEquals(8,usb[8+12]);
    }
    @Test public void paddingWhenBulkBoundary(){
        byte[] eth=new byte[504];
        byte[] usb=AsixFrame.transmit(eth,504);
        assertEquals(520,usb.length);
        assertEquals(0x10,usb[3]&0x10);
    }
    @Test public void aggregatedFrames(){
        byte[] usb=bundle(frame(60,1),frame(60,2));
        List<byte[]> got=AsixFrame.receive(usb,usb.length);
        assertEquals(2,got.size());
        assertEquals(1,got.get(0)[5]);
        assertEquals(2,got.get(1)[5]);
    }
    @Test public void damagedFrameIsDropped(){
        byte[] usb=bundle(frame(60,1));
        usb[65]&=(byte)~0x08;
        assertTrue(AsixFrame.receive(usb,usb.length).isEmpty());
    }
    @Test public void shortBufferIsEmpty(){
        assertTrue(AsixFrame.receive(new byte[3],3).isEmpty());
        assertTrue(AsixFrame.receive(new byte[16],16).isEmpty());
    }
    @Test public void phy(){
        assertEquals("1000 Мбит/с · Full Duplex",AsixFrame.phy(0xa400));
        assertEquals(RtlLink.DOWN,AsixFrame.phy(0));
    }
    private static byte[] frame(int size,int mark){
        byte[] b=new byte[size];
        b[5]=(byte)mark;b[12]=8;b[13]=0;
        return b;
    }
    private static byte[] bundle(byte[]... frames){
        int data=0;
        for(byte[] frame:frames)data+=(frame.length+7)&~7;
        byte[] usb=new byte[data+frames.length*8+8];
        int at=0;
        for(int i=0;i<frames.length;i++){
            byte[] frame=frames[i];
            System.arraycopy(frame,0,usb,at,frame.length);
            long desc=((long)frame.length<<16)|AsixFrame.RX_OK;
            put64(usb,data+i*8,desc);
            at+=(frame.length+7)&~7;
        }
        long header=frames.length|((long)data<<13);
        put64(usb,usb.length-8,header);
        return usb;
    }
    private static void put64(byte[] b,int at,long value){
        for(int i=0;i<8;i++)b[at+i]=(byte)(value>>>(8*i));
    }
}
