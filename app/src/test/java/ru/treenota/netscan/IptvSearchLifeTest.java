package ru.treenota.netscan;

import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;

public class IptvSearchLifeTest {
    final byte[] mac={2,1,2,3,4,5};
    final byte[] local={(byte)192,(byte)168,1,20};

    @After public void clean(){LinkHub.haltIo=false;}

    @Test public void naturalFinishFreezesTimerAndKeepsResults(){
        IptvAutoJob job=new IptvAutoJob(1_000);
        job.generation=1;
        job.addStream(new IptvAutoHit("239.10.37.1",5500,"10.0.0.8","MPEG-TS",true,false,"пассивный UDP","",new byte[]{0x47},1));
        job.finish(4_000,"Поиск завершён");
        assertTrue(job.done);
        assertFalse(job.running);
        assertEquals(3_000,job.elapsedMs(4_000));
        assertEquals(3_000,job.elapsedMs(20_000));
        assertTrue(job.report(20_000).contains("Прошло 3 с"));
        assertEquals(1,job.confirmed());
        assertEquals("Поиск завершён",job.stage);
    }

    @Test public void manualStopFreezesTimer(){
        IptvScanJob job=new IptvScanJob(IptvScan.parse("239.10.37.1","239.10.37.2","5500","200"),1_000);
        job.generation=2;
        job.finish(2_500,"Поиск остановлен");
        job.cancelled=true;
        assertEquals(1_500,job.elapsedMs(9_000));
        assertTrue(job.report(9_000).contains("Поиск остановлен"));
        assertTrue(job.report(9_000).contains("Прошло 1 с"));
        assertFalse(job.running);
    }

    @Test public void restartStartsTimerFromZeroAndIgnoresOldCallbacks(){
        IptvAutoJob first=new IptvAutoJob(1_000);
        first.generation=1;
        first.finish(5_000,"Поиск завершён");
        IptvAutoJob second=new IptvAutoJob(8_000);
        second.generation=2;
        assertEquals(0,second.elapsedMs(8_000));
        assertEquals(1_000,second.elapsedMs(9_000));
        assertFalse(first.current(2));
        assertTrue(second.current(2));
        first.stage="устаревший callback";
        assertEquals("Поиск готовится",second.stage);
    }

    @Test public void autoAndManualSessionsFinishAndReleaseMembership(){
        CableRun auto=new CableRun(CableRun.Mode.IPTV,s->{});
        auto.iptvAuto=new IptvAutoJob(0);
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        String autoResult=new IptvAutoSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            return -1;
        },q->{sent.add(q.clone());return q.length;},auto,mac,local,()->time[0]).open(new byte[2048]);
        assertTrue(auto.iptvAuto.done);
        assertFalse(auto.iptvAuto.running);
        assertTrue(auto.iptvAuto.finishedMs>0);
        long frozen=auto.iptvAuto.elapsedMs(auto.iptvAuto.finishedMs);
        assertEquals(frozen,auto.iptvAuto.elapsedMs(auto.iptvAuto.finishedMs+15_000));
        assertTrue(autoResult.contains("Прошло"));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
        assertFalse(auto.iptvWantFilter);

        CableRun scan=new CableRun(CableRun.Mode.IPTV,s->{});
        scan.iptvScan=new IptvScanJob(IptvScan.parse("239.10.37.1","239.10.37.1","5500","200"),0);
        List<byte[]> scanSent=new ArrayList<>();
        long[] scanTime={0};
        new IptvScanSession((b,t)->{scanTime[0]+=Math.max(1,t)*1_000_000L;return -1;},
            q->{scanSent.add(q.clone());return q.length;},scan,mac,local,()->scanTime[0]).open(new byte[2048]);
        assertTrue(scan.iptvScan.done);
        assertFalse(scan.iptvScan.running);
        assertEquals(scan.iptvScan.elapsedMs(scan.iptvScan.finishedMs),scan.iptvScan.elapsedMs(scan.iptvScan.finishedMs+8_000));
        assertTrue(scanSent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
    }

    @Test public void cancelAndAdapterLossFinishSearch(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptvAuto=new IptvAutoJob(0);
        int[] reads={0};
        long[] time={0};
        new IptvAutoSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==2)run.cancel();
            return -1;
        },q->q.length,run,mac,local,()->time[0]).open(new byte[2048]);
        assertTrue(run.iptvAuto.done);
        assertTrue(run.iptvAuto.cancelled);
        assertTrue(run.iptvAuto.stage.contains("остановлен"));

        CableRun lost=new CableRun(CableRun.Mode.IPTV,s->{});
        lost.iptvScan=new IptvScanJob(IptvScan.parse("239.10.37.1","239.10.37.3","5500","200"),0);
        int[] lostReads={0};
        long[] lostTime={0};
        new IptvScanSession((b,t)->{
            lostTime[0]+=Math.max(1,t)*1_000_000L;
            if(++lostReads[0]==2)LinkHub.haltIo=true;
            return -1;
        },q->q.length,lost,mac,local,()->lostTime[0]).open(new byte[2048]);
        assertTrue(lost.iptvScan.done);
        assertTrue(lost.iptvScan.status.contains("адаптер недоступен"));
        assertEquals(lost.iptvScan.elapsedMs(lost.iptvScan.finishedMs),lost.iptvScan.elapsedMs(lost.iptvScan.finishedMs+5_000));
    }

    private byte[] ipOf(byte[] frame){
        if(frame.length<34)return new byte[0];
        int total=Dhcp.word(frame,16);
        return Arrays.copyOfRange(frame,14,Math.min(frame.length,14+total));
    }
}
