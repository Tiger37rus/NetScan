package ru.treenota.netscan;

import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.IptvQuality.*;
import static ru.treenota.netscan.IptvServiceInfoTest.packet;

public class IptvQualityTest {
    @Test public void stableOnlyWithOngoingDataAndRecovery(){
        IptvQuality q=new IptvQuality();
        q.tick(10*SECOND,IptvMeter.State.WAITING);
        assertFalse(OK.equals(q.status()));
        for(int i=0;i<50;i++)q.packet(i*SECOND/10,false,false,false);
        assertFalse(OK.equals(q.status()));
        q.packet(5*SECOND,false,false,false);
        assertEquals(OK,q.status());
        q.packet(5*SECOND+1,true,false,false);
        assertEquals(BAD,q.status());
        assertTrue(q.detail().contains("TS"));
        for(int i=1;i<=300;i++)q.packet(5*SECOND+1+i*SECOND/10,false,false,false);
        assertEquals(OK,q.status());
        assertEquals(0,q.pauses());
    }

    @Test public void stallCountsOnceAcrossTicks(){
        IptvQuality q=new IptvQuality();
        q.packet(0,false,false,false);
        q.tick(PAUSE-1,IptvMeter.State.FLOWING);
        assertEquals(0,q.pauses());
        q.tick(PAUSE,IptvMeter.State.FLOWING);
        assertEquals(STALLED,q.status());
        q.tick(4*SECOND,IptvMeter.State.INTERRUPTED);
        assertEquals(INTERRUPTED,q.status());
        assertEquals(1,q.pauses());
        q.packet(5*SECOND,false,false,false);
        assertEquals(1,q.pauses());
        assertEquals(5000,q.maxMs());
        assertEquals(BAD,q.status());
        q.tick(5*SECOND,IptvMeter.State.STOPPED);
        assertFalse(warning(q.status()));
    }

    private static byte[] rtp(int seq,int ts,int source){
        byte[] b=new byte[200];b[0]=(byte)128;b[1]=33;
        Dhcp.put(b,2,seq);Dhcp.put(b,4,ts>>>16);Dhcp.put(b,6,ts);
        Dhcp.put(b,10,source);System.arraycopy(packet(256,seq,0),0,b,12,188);
        return b;
    }
    @Test public void jitterConvertsClockAndWraps(){
        IptvRtpStats s=new IptvRtpStats();
        s.accept(rtp(65535,-4500,1),0);
        assertFalse(s.measured);
        s.accept(rtp(0,4500,1),100_000_000L);
        assertEquals(0,s.lost);
        assertEquals(0.0,s.jitterMs(),0.0001);
        s.accept(rtp(1,13500,1),216_000_000L);
        assertEquals(1.0,s.jitterMs(),0.0001);
        s.accept(rtp(400,0,2),300_000_000L);
        assertFalse(s.measured);
        assertEquals(0,s.lost);
    }
    @Test public void lateAndDuplicateRtpNeverCountTwice(){
        IptvRtpStats s=new IptvRtpStats();
        s.accept(rtp(1,0,1),0);
        assertTrue(s.accept(rtp(4,900,1),10_000_000L));
        assertEquals(2,s.lost);
        for(int i=0;i<2;i++)s.accept(rtp(3,600,1),11_000_000L);
        assertEquals(1,s.lost);
        s.accept(rtp(5,1200,1),12_000_000L);
        s.accept(rtp(2,300,1),13_000_000L);
        assertEquals(0,s.lost);
    }
    private static IptvMeter meter(){
        return new IptvMeter(new IptvChannel("Тест","239.1.1.1",1234,IptvChannel.Kind.UDP,"",""),0);
    }
    private static void send(IptvMeter m,byte[] payload,long now){
        byte[] b=new byte[payload.length+28];b[0]=69;b[9]=17;
        System.arraycopy(IptvAddress.parse("239.1.1.1"),0,b,16,4);
        Dhcp.put(b,2,b.length);Dhcp.put(b,22,1234);Dhcp.put(b,24,payload.length+8);
        System.arraycopy(payload,0,b,28,payload.length);
        m.packet(b,b.length,now);
        m.tick(now,false,false,false);
    }
    @Test public void corruptPacketSeparateFromSequenceErrorAndUdpLoss(){
        IptvMeter m=meter();
        send(m,packet(256,0,0),1);
        byte[] damaged=packet(256,1,0);damaged[1]|=128;
        send(m,damaged,1000);
        send(m,packet(256,2,0),2000);
        IptvDiagnostics result=new IptvDiagnostics(m.report());
        assertEquals(BAD,result.status);
        String report=result.text(null);
        assertTrue(report.contains("Повреждено пакетов TS · 1"));
        assertTrue(report.contains("Ошибки последовательности MPEG-TS 0"));
        assertTrue(report.contains("Потери UDP не измеряются"));
        assertFalse(report.contains("Джиттер RTP"));
        assertFalse(report.contains("Обнаруженные UDP-потоки"));
    }
    @Test public void udpWithoutTsCannotBeStable(){
        IptvMeter m=meter();
        for(int i=0;i<70;i++)send(m,new byte[]{1,2,3},i*SECOND/10);
        assertFalse(new IptvDiagnostics(m.report()).status.equals(OK));
        assertEquals(0,m.tsBytes);
    }
    @Test public void sustainedRateDoesNotOverflowAfterTwoGigabytes(){
        IptvMeter m=meter();
        m.packets=6000000;m.firstNs=1;m.lastNs=3600*SECOND+1;m.bytes=2250000000L;
        m.tick(m.lastNs,false,false,false);
        assertEquals(5000000,m.avgBps);
    }

    @Test public void fullRateStreamMeasuresEveryPacketWhileLimitingUiUpdates(){
        IptvMeter m=meter();
        int reports=0;
        byte[] burst=new byte[188*7];
        for(int i=0;i<3000;i++){
            for(int j=0;j<7;j++)System.arraycopy(packet(256,i*7+j,0),0,burst,188*j,188);
            long now=i*2_000_000L;
            send(m,burst,now);
            if(m.reportDue(now))reports++;
        }
        assertEquals(24,reports);
        assertEquals(21000,m.mpeg.packets);
        assertEquals(0,m.tsErrors);
        assertEquals(OK,new IptvDiagnostics(m.report()).status);
        m.tick(6*SECOND,false,true,false);
        assertTrue(m.reportDue(6*SECOND));
        assertTrue(m.report().contains("Пакетов 3000"));
    }
}
