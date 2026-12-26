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
        assertEquals(AsixFrame.txChecksum(64),(int)((AsixFrame.get64(usb,0)>>>21)&0x7f));
        assertEquals(8,usb[8+12]);
    }
    @Test public void paddingWhenBulkBoundary(){
        byte[] eth=new byte[504];
        byte[] usb=AsixFrame.transmit(eth,504);
        assertEquals(520,usb.length);
        assertEquals(0x10,usb[3]&0x10);
    }
    @Test public void dhcpDiscoverUsesAx88179bHeader(){
        byte[] eth=Dhcp.discover();
        assertEquals(342,eth.length);
        assertEquals(0x08,eth[12]&255);
        assertEquals(0x00,eth[13]&255);
        byte[] usb=AsixFrame.transmit(eth,eth.length);
        assertEquals(352,usb.length);
        assertEquals(342,(int)(AsixFrame.get64(usb,0)&0x1fffffL));
        assertEquals(AsixFrame.txChecksum(342),(int)((AsixFrame.get64(usb,0)>>>21)&0x7f));
        assertEquals(0x08,usb[8+12]&255);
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
    @Test public void alignedHeaderSlackIsAccepted(){
        byte[] usb=bundle(frame(60,1));
        byte[] padded=new byte[usb.length+16];
        System.arraycopy(usb,0,padded,0,usb.length-8);
        System.arraycopy(usb,usb.length-8,padded,padded.length-8,8);
        long header=AsixFrame.get64(padded,padded.length-8);
        int count=(int)(header&0x1fff);
        int offset=usb.length-8-count*8;
        header=(header & ~0xffffe000L) | ((long)offset<<13);
        AsixFrame.put64(padded,padded.length-8,header);
        AsixFrame.Rx rx=AsixFrame.decode(padded,padded.length);
        assertTrue(rx.brief(),rx.ok());
        assertEquals(1,rx.frames.size());
    }
    @Test public void ipAlignSkipsTwoBytes(){
        byte[] eth=frame(60,7);
        byte[] usb=bundleAligned(eth);
        AsixFrame.Rx rx=AsixFrame.decode(usb,usb.length);
        assertTrue(rx.brief(),rx.ok());
        assertTrue(rx.ipAlign);
        assertEquals(7,rx.frames.get(0)[5]);
        assertEquals(8,rx.frames.get(0)[12]);
    }
    @Test public void rejectReasonIsNamed(){
        AsixFrame.Rx rx=AsixFrame.decode(new byte[16],16);
        assertFalse(rx.ok());
        assertNotNull(rx.reason);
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
            AsixFrame.put64(usb,data+i*8,desc);
            at+=(frame.length+7)&~7;
        }
        long header=frames.length|((long)data<<13);
        AsixFrame.put64(usb,usb.length-8,header);
        return usb;
    }
    private static byte[] bundleAligned(byte[] frame){
        int raw=frame.length+2;
        int padded=(raw+7)&~7;
        byte[] usb=new byte[padded+8+8];
        System.arraycopy(frame,0,usb,2,frame.length);
        long desc=((long)raw<<16)|AsixFrame.RX_OK;
        AsixFrame.put64(usb,padded,desc);
        long header=1|((long)padded<<13);
        AsixFrame.put64(usb,usb.length-8,header);
        return usb;
    }
}
