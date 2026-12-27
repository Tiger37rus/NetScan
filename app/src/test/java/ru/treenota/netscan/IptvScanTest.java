package ru.treenota.netscan;

import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;

public class IptvScanTest {
    final byte[] mac={2,1,2,3,4,5};
    final byte[] local={(byte)192,(byte)168,1,20};
    final byte[] group={(byte)239,10,10,1};
    final byte[] next={(byte)239,10,10,2};
    final byte[] source={10,0,0,8};

    @After public void clean(){LinkHub.haltIo=false;}

    @Test public void multicastRangeAndPortAreValidated(){
        IptvScan scan=IptvScan.parse("239.1.1.1","239.1.1.3","1234","1000");
        assertEquals(3,scan.size());
        assertEquals("239.1.1.2",scan.address(1));
        try{IptvScan.parse("192.168.1.1","239.1.1.3","1234","1000");fail();}
        catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("multicast"));}
        try{IptvScan.parse("239.1.1.9","239.1.1.3","1234","1000");fail();}
        catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("больше"));}
        try{IptvScan.parse("239.1.1.1","239.1.1.3","0","1000");fail();}
        catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("Порт"));}
        try{IptvScan.parse("239.1.1.1","239.1.1.3","1234","50");fail();}
        catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("ожидания"));}
    }

    @Test public void rangeSizeIsLimited(){
        IptvScan ok=IptvScan.parse("239.0.0.0","239.0.3.255","1234","200");
        assertEquals(1024,ok.size());
        try{IptvScan.parse("239.0.0.0","239.0.4.0","1234","200");fail();}
        catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("1024"));}
    }

    @Test public void mpegTsAndForeignUdpStaySeparate(){
        byte[] ts=new byte[188];
        ts[0]=0x47;
        assertTrue(IptvScan.mpegTs(ts));
        assertEquals("MPEG-TS",IptvScan.format(ts));
        byte[] rtp=new byte[200];
        rtp[0]=(byte)0x80;rtp[12]=0x47;
        assertTrue(IptvScan.mpegTs(rtp));
        assertEquals("RTP MPEG-TS",IptvScan.format(rtp));
        byte[] other=new byte[]{1,2,3,4,5};
        assertFalse(IptvScan.mpegTs(other));
        assertEquals("UDP, формат не распознан",IptvScan.format(other));
        IptvScan.Probe probe=new IptvScan.Probe("239.10.10.1",1234);
        probe.accept(other,1);
        IptvScanHit hit=probe.hit();
        assertNotNull(hit);
        assertFalse(hit.mpeg);
        probe.accept(ts,2);
        assertTrue(probe.hit().mpeg);
    }

    @Test public void timeoutDoesNotClaimTheChannelIsMissing(){
        IptvScan.Probe probe=new IptvScan.Probe("239.10.10.1",1234);
        assertNull(probe.hit());
        assertEquals("Поток не обнаружен за время проверки",probe.miss());
        assertFalse(probe.miss().contains("канала нет"));
    }

    @Test public void sequentialScanJoinsLeavesAndKeepsPlayerOff(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptvScan=new IptvScanJob(IptvScan.parse("239.10.10.1","239.10.10.2","1234","200"),0);
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        long[] time={0};
        IptvScanSession session=new IptvScanSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            reads[0]++;
            if(reads[0]==2){
                byte[] ts=new byte[188];ts[0]=0x47;
                byte[] frame=eth(group,udpIp(group,1234,source,ts));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(reads[0]==5){
                byte[] frame=eth(next,udpIp(next,1234,source,new byte[]{9,9,9}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,mac,local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(result.contains("Поиск завершён"));
        assertEquals(2,run.iptvScan.checked);
        assertEquals(1,run.iptvScan.found());
        assertEquals(1,run.iptvScan.unknown());
        assertTrue(run.iptvScan.hits().get(0).mpeg);
        assertFalse(run.iptvScan.hits().get(1).mpeg);
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.V2_REPORT));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
        assertEquals(IptvPlay.State.IDLE,run.iptvPlay.state);
        assertFalse(run.iptvPipe.encrypted());
    }

    @Test public void cancelAndAdapterLossReleaseMembership(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptvScan=new IptvScanJob(IptvScan.parse("239.10.10.1","239.10.10.4","1234","1000"),0);
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        long[] time={0};
        IptvScanSession session=new IptvScanSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==2)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,mac,local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(result.contains("остановлен"));
        assertTrue(run.iptvScan.cancelled);
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
        assertTrue(run.iptvScan.checked<4);

        CableRun lost=new CableRun(CableRun.Mode.IPTV,s->{});
        lost.iptvScan=new IptvScanJob(IptvScan.parse("239.10.10.1","239.10.10.3","1234","1000"),0);
        List<byte[]> lostSent=new ArrayList<>();
        int[] lostReads={0};
        long[] lostTime={0};
        IptvScanSession drop=new IptvScanSession((b,t)->{
            lostTime[0]+=Math.max(1,t)*1_000_000L;
            if(++lostReads[0]==2)LinkHub.haltIo=true;
            return -1;
        },q->{lostSent.add(q.clone());return q.length;},lost,mac,local,()->lostTime[0]);
        String lostResult=drop.open(new byte[2048]);
        assertTrue(lostResult.contains("адаптер недоступен"));
        assertTrue(lostSent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
    }

    @Test public void liveStaticScanDoesNotOpenSecondReader(){
        StaticProfile profile=new StaticProfile("Тест","192.168.1.20;255.255.255.0;;;");
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},profile);
        run.iptvScan=new IptvScanJob(IptvScan.parse("239.10.10.1","239.10.10.1","1234","1000"),0);
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        boolean[] sentTs={false};
        long[] time={1_000_000_000L};
        StaticSession session=new StaticSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            reads[0]++;
            if(!sentTs[0] && run.iptvScanAttach!=null){
                sentTs[0]=true;
                byte[] ts=new byte[188];ts[0]=0x47;
                byte[] frame=eth(group,udpIp(group,1234,source,ts));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(run.iptvScan.done || reads[0]>120)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,profile,mac,()->time[0]);
        session.open(new byte[2048]);
        assertTrue(run.iptvScan.done);
        assertEquals(1,run.iptvScan.found());
        assertTrue(sent.stream().anyMatch(f->f.length>30 && Igmp.type(Arrays.copyOfRange(f,14,f.length),f.length-14)==Igmp.V2_REPORT));
        assertTrue(sent.stream().anyMatch(f->f.length>30 && Igmp.type(Arrays.copyOfRange(f,14,f.length),f.length-14)==Igmp.LEAVE));
        assertFalse(sent.stream().anyMatch(f->f.length>36 && Dhcp.word(f,36)==67));
        assertEquals(IptvPlay.State.IDLE,run.iptvPlay.state);
    }

    @Test public void duplicatesAreSkippedAndPlaybackStillWorksAfterScan(){
        IptvList list=new IptvList(null,"Тест");
        list.channels.add(new IptvChannel("Уже есть","239.10.10.1",1234,IptvChannel.Kind.UDP,"",""));
        List<IptvScanHit> hits=List.of(
            new IptvScanHit("239.10.10.1",1234,true,false,"MPEG-TS",1000,3),
            new IptvScanHit("239.10.10.2",1234,true,false,"MPEG-TS",2000,4),
            new IptvScanHit("239.10.10.3",1234,false,false,"UDP, формат не распознан",0,1));
        assertEquals(1,IptvScan.addConfirmed(list,hits));
        assertEquals(2,list.channels.size());
        assertEquals(0,IptvScan.addConfirmed(list,hits));
        assertEquals(2,list.channels.size());

        CableRun scanRun=new CableRun(CableRun.Mode.IPTV,s->{});
        scanRun.iptvScan=new IptvScanJob(IptvScan.parse("239.10.10.1","239.10.10.1","1234","200"),0);
        long[] time={0};
        new IptvScanSession((b,t)->{time[0]+=Math.max(1,t)*1_000_000L;return -1;},
            q->q.length,scanRun,mac,local,()->time[0]).open(new byte[2048]);
        assertTrue(scanRun.iptvScan.done);

        CableRun play=new CableRun(CableRun.Mode.IPTV,s->{});
        play.iptv=new IptvChannel("Тест","239.10.10.1",1234,IptvChannel.Kind.UDP,"","");
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        long[] playTime={0};
        String result=new IptvSession((b,t)->{
            playTime[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==3){
                byte[] frame=eth(group,udpIp(group,1234,source,new byte[]{1}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(reads[0]>6)play.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},play,mac,local,()->playTime[0]).open(new byte[2048]);
        assertTrue(result.contains("Пакетов"));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.V2_REPORT));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
    }

    private byte[] udpIp(byte[] dest,int port,byte[] src,byte[] payload){
        byte[] ip=new byte[28+payload.length];
        ip[0]=0x45;put(ip,2,ip.length);ip[8]=1;ip[9]=17;
        System.arraycopy(src,0,ip,12,4);System.arraycopy(dest,0,ip,16,4);
        put(ip,20,4000);put(ip,22,port);put(ip,24,8+payload.length);
        System.arraycopy(payload,0,ip,28,payload.length);
        return ip;
    }
    private byte[] eth(byte[] destIp,byte[] ip){
        byte[] frame=new byte[14+ip.length];
        System.arraycopy(IptvAddress.mac(destIp),0,frame,0,6);
        frame[6]=2;put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        return frame;
    }
    private byte[] ipOf(byte[] frame){
        if(frame.length<34)return new byte[0];
        int total=Dhcp.word(frame,16);
        return Arrays.copyOfRange(frame,14,Math.min(frame.length,14+total));
    }
}
