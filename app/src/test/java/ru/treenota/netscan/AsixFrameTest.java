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
    @Test public void transmitAddsClassicHeader(){
        byte[] eth=new byte[64];
        eth[12]=8;eth[13]=0;
        byte[] usb=AsixFrame.transmit(eth,64);
        assertEquals(72,usb.length);
        assertEquals(64,AsixFrame.get32(usb,0));
        assertEquals(0,AsixFrame.get32(usb,4));
        assertEquals(8,usb[8+12]);
    }
    @Test public void paddingWhenBulkBoundary(){
        byte[] eth=new byte[504];
        byte[] usb=AsixFrame.transmit(eth,504);
        assertEquals(516,usb.length);
        assertEquals(0x80008000,AsixFrame.get32(usb,4));
    }
    @Test public void dhcpDiscoverUsesClassicHeader(){
        byte[] eth=Dhcp.discover();
        assertEquals(342,eth.length);
        assertEquals(0x08,eth[12]&255);
        assertEquals(0x00,eth[13]&255);
        byte[] usb=AsixFrame.transmit(eth,eth.length);
        assertEquals(350,usb.length);
        assertEquals(342,AsixFrame.get32(usb,0));
        assertEquals(0,AsixFrame.get32(usb,4));
        assertEquals(0x08,usb[8+12]&255);
    }
    @Test public void classicAggregatedFramesWithDummyHeaders(){
        byte[] usb=classicBundle(frame(60,1),frame(60,2));
        AsixFrame.Rx rx=AsixFrame.decode(usb,usb.length);
        assertTrue(rx.brief(),rx.ok());
        assertEquals("classic",rx.layout);
        assertEquals(4,rx.count);
        assertEquals(2,rx.frames.size());
        assertEquals(1,rx.frames.get(0)[5]);
        assertEquals(2,rx.frames.get(1)[5]);
    }
    @Test public void classicHeaderUsesLastFourBytes(){
        byte[] usb=classicBundle(frame(64,3));
        int header=AsixFrame.get32(usb,usb.length-4);
        assertEquals(2,header&0xffff);
        AsixFrame.Rx rx=AsixFrame.decodeClassic(usb,usb.length);
        assertTrue(rx.brief(),rx.ok());
        assertEquals(3,rx.frames.get(0)[5]);
        assertEquals(8,rx.frames.get(0)[12]);
    }
    @Test public void classicPadIsSkippedWhenPresent(){
        byte[] eth=frame(60,7);
        byte[] usb=classicPadded(eth);
        AsixFrame.Rx rx=AsixFrame.decode(usb,usb.length);
        assertTrue(rx.brief(),rx.ok());
        assertTrue(rx.ipAlign);
        assertEquals(7,rx.frames.get(0)[5]);
        assertEquals(8,rx.frames.get(0)[12]);
    }
    @Test public void fieldLikeClassicHeaderIsParsed(){
        byte[] eth=frame(80,9);
        byte[] usb=classicBundle(eth);
        AsixFrame.Rx wrong=AsixFrame.decode179a(usb,usb.length);
        assertFalse(wrong.ok());
        AsixFrame.Rx rx=AsixFrame.decode(usb,usb.length);
        assertTrue(rx.brief(),rx.ok());
        assertEquals("classic",rx.layout);
        assertEquals(9,rx.frames.get(0)[5]);
    }
    @Test public void damagedClassicFrameIsDropped(){
        byte[] usb=classicBundle(frame(60,1));
        int desc=AsixFrame.get32(usb,((AsixFrame.get32(usb,usb.length-4)>>>16)&0xffff));
        AsixFrame.put32(usb,((AsixFrame.get32(usb,usb.length-4)>>>16)&0xffff),desc|AsixFrame.DROP_ERR);
        assertTrue(AsixFrame.receive(usb,usb.length).isEmpty());
    }
    @Test public void ax179aFallbackStillWorks(){
        byte[] usb=bundle179a(frame(60,1),frame(60,2));
        List<byte[]> got=AsixFrame.receive(usb,usb.length);
        assertEquals(2,got.size());
        assertEquals(1,got.get(0)[5]);
        assertEquals(2,got.get(1)[5]);
    }
    @Test public void shortBufferIsEmpty(){
        assertTrue(AsixFrame.receive(new byte[3],3).isEmpty());
        assertTrue(AsixFrame.receive(new byte[16],16).isEmpty());
    }
    @Test public void rejectReasonIsNamed(){
        AsixFrame.Rx rx=AsixFrame.decode(new byte[16],16);
        assertFalse(rx.ok());
        assertNotNull(rx.reason);
    }
    @Test public void frameKinds(){
        byte[] arp=frame(60,1);arp[12]=8;arp[13]=6;
        assertEquals("ARP",AsixFrame.kind(arp));
        byte[] ip=frame(60,1);
        assertEquals("IPv4",AsixFrame.kind(ip));
        byte[] ip6=frame(60,1);ip6[12]= (byte)0x86;ip6[13]=(byte)0xdd;
        assertEquals("IPv6",AsixFrame.kind(ip6));
        byte[] pad=frame(60,1);pad[12]=(byte)0x88;pad[13]=0x63;
        assertEquals("PPPoE-Discovery",AsixFrame.kind(pad));
        pad[13]=0x64;
        assertEquals("PPPoE-Session",AsixFrame.kind(pad));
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
    private static byte[] classicBundle(byte[]... frames){
        int data=0;
        for(byte[] frame:frames)data+=(frame.length+7)&~7;
        int meta=frames.length*8;
        int pad=((data+meta+4)%8)==0?0:4;
        byte[] usb=new byte[data+meta+pad+4];
        int at=0;
        int descAt=data;
        for(byte[] frame:frames){
            System.arraycopy(frame,0,usb,at,frame.length);
            AsixFrame.put32(usb,descAt,(frame.length<<16));
            AsixFrame.put32(usb,descAt+4,AsixFrame.DROP_ERR);
            at+=(frame.length+7)&~7;
            descAt+=8;
        }
        AsixFrame.put32(usb,usb.length-4,(frames.length*2)| (data<<16));
        return usb;
    }
    private static byte[] classicPadded(byte[] frame){
        int raw=frame.length+2;
        int occupied=(raw+7)&~7;
        byte[] usb=new byte[occupied+8+4+4];
        System.arraycopy(frame,0,usb,2,frame.length);
        AsixFrame.put32(usb,occupied,raw<<16);
        AsixFrame.put32(usb,occupied+4,AsixFrame.DROP_ERR);
        AsixFrame.put32(usb,usb.length-4,2|(occupied<<16));
        return usb;
    }
    private static byte[] bundle179a(byte[]... frames){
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
}
