package ru.treenota.netscan;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
import static ru.treenota.netscan.IptvServiceInfo.Access.*;

public class IptvServiceInfoTest {
    static byte[] packet(int pid,int cc,int sc){
        byte[] b=new byte[188];
        b[0]=0x47;b[1]=(byte)(pid>>8);b[2]=(byte)pid;b[3]=(byte)(16|(cc&15)|(sc<<6));
        return b;
    }
    static byte[] section(int type,int id,int... body){
        byte[] b=new byte[12+body.length];
        b[0]=(byte)type; b[1]=(byte)(0xb0|((b.length-3)>>8));b[2]=(byte)(b.length-3);
        b[3]=(byte)(id>>8);b[4]=(byte)id;b[5]=(byte)0xc1;
        for(int i=0;i<body.length;i++)b[8+i]=(byte)body[i];
        stamp(b);
        return b;
    }
    static void stamp(byte[] b){
        int crc=IptvServiceInfo.crc(b,b.length-4);
        for(int i=0;i<4;i++)b[b.length-4+i]=(byte)(crc>>>(24-i*8));
    }
    static byte[] psi(int pid,int cc,byte[] section){
        byte[] b=packet(pid,cc,0);
        b[1]|=64;
        Arrays.fill(b,5,b.length,(byte)255);
        System.arraycopy(section,0,b,5,Math.min(183,section.length));
        return b;
    }
    static byte[] pat(){return psi(0,0,section(0,11,0,0,224,16,0,1,224,80,0,2,224,81));}
    static byte[] pmt(){return psi(80,0,section(2,1,225,0,240,0,27,225,0,240,0,3,225,1,240,0));}

    @Test public void needsValidTablesAndObservedTracks(){
        IptvTs ts=new IptvTs();
        ts.feed(packet(256,0,2));
        ts.feed(pat());
        byte[] bad=pmt();bad[15]^=1;
        ts.feed(bad);
        ts.feed(packet(256,1,2));
        assertEquals(UNKNOWN,ts.service.access());
        byte[] good=pmt();good[3]++;
        ts.feed(good);
        for(int i=0;i<24;i++)ts.feed(packet(256,i,0));
        assertEquals(UNKNOWN,ts.service.access());
        ts.feed(packet(257,0,0));
        assertEquals(CLEAR,ts.service.access());
        ts.feed(packet(257,1,3));
        assertTrue(ts.encrypted);
        ts.reset();
        assertEquals(UNKNOWN,ts.service.access());
    }
    @Test public void otherServiceStuffingAndDamagedPacketsDontFlag(){
        IptvTs ts=new IptvTs();
        ts.feed(pat());ts.feed(pmt());
        ts.feed(psi(81,0,section(2,2,225,2,240,0,27,225,2,240,0)));
        ts.feed(packet(258,0,2));ts.feed(packet(8191,0,3));ts.feed(packet(256,0,1));
        byte[] error=packet(256,1,2);error[1]|=128;ts.feed(error);
        byte[] empty=packet(256,2,2);empty[3]=(byte)0xa2;ts.feed(empty);
        assertFalse(ts.encrypted);
        ts.feed(packet(256,3,2));assertTrue(ts.encrypted);
    }
    @Test public void splitSectionAndVersionChange(){
        IptvServiceInfo s=new IptvServiceInfo();
        s.feed(pat());
        byte[] start=packet(80,0,0);
        start[1]|=64;start[3]=48;start[4]=(byte)172;
        System.arraycopy(pmt(),5,start,178,10);
        byte[] end=packet(80,1,0);
        System.arraycopy(pmt(),15,end,4,173);
        s.feed(start);s.feed(end);s.feed(packet(256,1,2));
        assertEquals(FLAGGED,s.access());
        byte[] change=section(2,1,225,4,240,0,27,225,4,240,0);
        change[5]+=2;stamp(change);
        s.feed(psi(80,2,change));s.feed(packet(256,2,2));
        assertEquals(UNKNOWN,s.access());
    }
    @Test public void probeKeepsMeasurementsAndAccess(){
        IptvScan.Probe p=new IptvScan.Probe("239.1.1.1",1234);
        p.accept(pat(),1);p.accept(pmt(),1000000);p.accept(packet(256,0,2),2000000);
        IptvAutoHit auto=new IptvAutoHit(p.hit(),"test");
        assertEquals(FLAGGED,auto.scanHit().access);
        assertEquals(3,auto.packets);
        assertTrue(auto.bps>0);
        assertEquals(FLAGGED,new IptvAutoHit(p.hit(),"test").scanHit().access);
    }
    @Test public void malformedOffsetsStayInsidePacket(){
        IptvTs ts=new IptvTs();
        ts.feed(pat());
        for(int i=0;i<=255;i++){
            byte[] b=psi(80,i,section(2,1,0,0,0,0));
            b[4]=(byte)i;
            ts.feed(b);b[3]|=32;ts.feed(b);
        }
        assertFalse(ts.encrypted);
    }
}
