package ru.treenota.netscan;

import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;

public class IptvAutoStageTest {
    final byte[] mac={2,1,2,3,4,5};
    final byte[] local={(byte)192,(byte)168,1,20};
    final byte[] source={10,0,0,8};

    @After public void clean(){LinkHub.haltIo=false;}

    @Test public void allCandidatesPassSecondStageAndStaySorted(){
        IptvAutoJob job=new IptvAutoJob(1);
        for(int i=1;i<=21;i++)
            job.planned.add(new IptvAutoHint("239.10.37."+i,5500,"локальный плейлист",false));
        job.addStream(hit("239.10.37.1",true,"Первый"));
        job.ensureCandidates();
        List<IptvAutoHit> cards=IptvSearchView.cards(job.streams());
        assertEquals(21,cards.size());
        assertEquals("239.10.37.1",cards.get(0).group);
        assertEquals("239.10.37.21",cards.get(20).group);
        IptvAutoNames pass=new IptvAutoNames(job);
        int seen=0;
        while(pass.next(seen*1_000_000L)!=null)seen++;
        assertEquals(21,seen);
        assertEquals(21,job.plannedCount);
    }

    @Test public void confirmedStreamWithoutNameStaysAvailable(){
        IptvAutoJob job=new IptvAutoJob(1);
        job.addStream(hit("239.10.37.15",true,""));
        job.ensureCandidates();
        IptvAutoHit card=IptvSearchView.cards(job.streams()).get(0);
        assertTrue(card.mpeg);
        assertFalse(card.hasName());
        assertEquals("239.10.37.15:5500",card.scanHit().title(null));
        assertEquals(1,job.confirmedHits().size());
    }

    @Test public void lateStreamAfterFastPassIsFoundOnSecondStage(){
        IptvAutoJob job=new IptvAutoJob(1);
        job.planned.add(new IptvAutoHint("239.10.37.8",5500,"плейлист",false));
        job.ensureCandidates();
        assertEquals(0,job.confirmed());
        IptvAutoNames pass=new IptvAutoNames(job);
        IptvAutoHit current=pass.next(0);
        assertEquals("239.10.37.8",current.group);
        byte[] ts=new byte[188];ts[0]=0x47;
        pass.payload(ts,10);
        assertTrue(current.mpeg);
        assertEquals(1,job.confirmed());
    }

    @Test public void failedRecheckKeepsEarlierConfirmation(){
        IptvAutoJob job=new IptvAutoJob(1);
        IptvAutoHit first=hit("239.10.37.11",true,"");
        job.addStream(first);
        job.addStream(IptvAutoHit.candidate(new IptvAutoHint("239.10.37.11",5500,"повтор",false)));
        assertTrue(job.streams().get(0).mpeg);
        assertEquals(1,job.confirmed());
        IptvAutoNames pass=new IptvAutoNames(job);
        pass.next(0);
        pass.payload(new byte[]{1,2,3},10);
        assertTrue(job.streams().get(0).mpeg);
        assertEquals(1,job.confirmed());
    }

    @Test public void knownPortCandidateRemainsPlayableAndIgmpWithoutPortIsNotChannel(){
        IptvAutoJob job=new IptvAutoJob(1);
        job.planned.add(new IptvAutoHint("239.10.37.19",5500,"плейлист",false));
        job.addGroup(new IptvAutoHint("239.10.37.19",0,"IGMP",false));
        job.ensureCandidates();
        IptvAutoHit card=IptvSearchView.cards(job.streams()).get(0);
        assertEquals("239.10.37.19:5500",card.key());
        assertFalse(card.mpeg);
        assertEquals(1,IptvSearchView.unconfirmedGroups(job.streams(),job.groups()).size());
        assertEquals(0,IptvSearchView.unconfirmedGroups(job.streams(),job.groups()).get(0).port);
        assertEquals(0,job.confirmed());
    }

    @Test public void namesMatchAddressAndPortAndUserTitleIsKept(){
        IptvList book=new IptvList(null,"Тест");
        book.channels.add(new IptvChannel("Моё имя","239.10.37.2",5500,IptvChannel.Kind.UDP,"",""));
        IptvAutoHit named=hit("239.10.37.2",true,"Сеть");
        IptvAutoHit other=hit("239.10.37.3",true,"Чужой");
        assertEquals("Моё имя",named.scanHit().title(book));
        assertEquals("Чужой",other.scanHit().title(book));
        assertEquals("Сеть",named.scanHit().title(null));
        jobDup();
    }

    @Test public void stopWorksOnBothStagesAndTimerFinishes(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        IptvAutoJob job=run.iptvAuto=new IptvAutoJob(0);
        job.planned.add(new IptvAutoHint("239.10.37.1",5500,"test",false));
        int[] reads={0};
        long[] time={0};
        new IptvAutoSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==8)run.cancel();
            return -1;
        },q->q.length,run,mac,local,()->time[0]).open(new byte[2048]);
        assertTrue(job.done);
        assertTrue(job.cancelled);
        assertEquals(job.elapsedMs(job.finishedMs),job.elapsedMs(job.finishedMs+9_000));

        CableRun second=new CableRun(CableRun.Mode.IPTV,s->{});
        IptvAutoJob names=second.iptvAuto=new IptvAutoJob(0);
        names.addStream(hit("239.10.37.1",true,""));
        int[] later={0};
        long[] clock={0};
        new IptvAutoSession((b,t)->{
            clock[0]+=Math.max(1,t)*1_000_000L;
            if(names.stage.startsWith("Подробная") && ++later[0]==2)second.cancel();
            return -1;
        },q->q.length,second,mac,local,()->clock[0]).open(new byte[2048]);
        assertTrue(names.done);
        assertTrue(names.cancelled);
        assertEquals(1,names.confirmed());
        assertEquals(names.elapsedMs(names.finishedMs),names.elapsedMs(names.finishedMs+4_000));
    }

    @Test public void manualSearchWaitAndRangeStayUnchanged(){
        IptvScan scan=IptvScan.parse("239.10.37.1","239.10.37.21","5500","200");
        assertEquals(21,scan.size());
        assertEquals(200,scan.waitMs);
        IptvScan slow=IptvScan.parse("239.10.37.1","239.10.37.21","5500","1000");
        assertEquals(1000,slow.waitMs);
    }

    @Test public void igmpChoiceIsStoredByName(){
        assertEquals(IptvMembership.Mode.AUTO,IptvMembership.Mode.read("AUTO"));
        assertEquals(IptvMembership.Mode.V2,IptvMembership.Mode.read("V2"));
        assertEquals(IptvMembership.Mode.V3,IptvMembership.Mode.read("V3"));
        assertEquals("Версия IGMP",IptvSearchView.SETTINGS_IGMP);
    }

    private void jobDup(){
        IptvAutoJob job=new IptvAutoJob(1);
        job.addStream(hit("239.10.37.1",true,""));
        job.addStream(hit("239.10.37.1",true,"Кино"));
        assertEquals(1,job.streams().size());
        assertEquals("Кино",job.streams().get(0).name);
    }

    private IptvAutoHit hit(String group,boolean mpeg,String name){
        return new IptvAutoHit(group,5500,"","MPEG-TS",mpeg,false,"test",name,new byte[]{0x47},1);
    }
}
