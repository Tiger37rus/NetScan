package ru.treenota.netscan;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.IptvMembership.Mode.*;

public class IptvMembershipTest {
    private static final String GROUP="239.1.1.5",SOURCE="192.0.2.7";
    private final byte[] mac={2,0,1,2,3,4},local={10,0,0,1};
    private final List<byte[]> sent=new ArrayList<>();
    private final LanMarker.Output out=b->{sent.add(b);return b.length;};
    private byte[] ip(int index){
        byte[] frame=sent.get(index);
        byte[] ip=IptvParse.ipv4(frame,frame.length);
        assertNotNull(ip);
        assertEquals(1,ip[8]);
        assertEquals(65535,Dhcp.sum(ip,0,24,0));
        assertEquals(65535,Dhcp.sum(ip,24,ip.length-24,0));
        assertArrayEquals(IptvAddress.mac(Arrays.copyOfRange(ip,16,20)),Arrays.copyOf(frame,6));
        return ip;
    }
    private void checkV3(int index,int type,String source){
        byte[] b=ip(index);
        assertEquals(0x22,b[24]);
        assertEquals("224.0.0.22",IptvAddress.text(Arrays.copyOfRange(b,16,20)));
        assertEquals(1,Dhcp.word(b,30));assertEquals(type,b[32]);assertEquals(0,b[33]);
        assertEquals(source==null?0:1,Dhcp.word(b,34));
        assertEquals(GROUP,IptvAddress.text(Arrays.copyOfRange(b,36,40)));
        assertEquals(source==null?40:44,b.length);
        if(source!=null)assertEquals(source,IptvAddress.text(Arrays.copyOfRange(b,40,44)));
    }
    private static byte[] query(boolean v3,String group){
        byte[] b=new byte[v3?32:28];
        b[0]=69;b[8]=1;b[9]=2;b[20]=17;b[21]=1;
        Dhcp.put(b,2,b.length);
        if(group!=null)System.arraycopy(IptvAddress.parse(group),0,b,24,4);
        Dhcp.put(b,22,~Dhcp.sum(b,20,b.length-20,0));
        return b;
    }
    @Test public void modeFallbackAndV2Leave(){
        assertEquals(AUTO,IptvMembership.Mode.read(null));
        assertEquals(AUTO,IptvMembership.Mode.read("unknown"));
        assertEquals(V3,IptvMembership.Mode.read("V3"));
        IptvMembership m=new IptvMembership(V2,out,mac,local);
        m.join(GROUP,SOURCE,0);
        m.query(query(true,null),0);
        m.tick(500000000L);m.leave();m.leave();
        assertEquals(3,sent.size());
        assertEquals(0x16,ip(0)[24]);assertEquals(0x16,ip(1)[24]);
        assertEquals(0x17,ip(2)[24]);
        assertEquals("224.0.0.2",IptvAddress.text(Arrays.copyOfRange(ip(2),16,20)));
    }
    @Test public void v3AnySourceRecordAndRetry(){
        IptvMembership m=new IptvMembership(V3,out,mac,local);
        assertTrue(m.join(GROUP,"",0));m.tick(1000000000L);
        m.query(query(false,null),1000000000L);
        m.tick(2000000000L);m.leave();
        checkV3(0,4,null);checkV3(1,4,null);checkV3(2,2,null);checkV3(3,3,null);
    }
    @Test public void autoWithSourceOnlySendsV3(){
        IptvMembership m=new IptvMembership(AUTO,out,mac,local);
        m.join(GROUP,SOURCE,0);m.query(query(true,GROUP),0);
        m.tick(150000000L);m.leave();m.tick(2000000000L);
        assertEquals(3,sent.size());
        checkV3(0,5,SOURCE);checkV3(1,1,SOURCE);checkV3(2,6,SOURCE);
    }
    @Test public void autoFollowsValidGeneralQuery(){
        IptvMembership m=new IptvMembership(AUTO,out,mac,local);
        m.join(GROUP,"",0);assertEquals(0x16,ip(0)[24]);
        byte[] bad=query(true,null);bad[30]++;
        m.query(bad,0);m.query(query(true,"239.2.2.2"),0);m.tick(200000000L);
        assertEquals(1,sent.size());
        m.query(query(true,null),200000000L);m.tick(400000000L);
        checkV3(1,2,null);assertTrue(m.description().contains("отправлен IGMPv3"));
        m.query(query(false,null),400000000L);m.tick(600000000L);
        assertEquals(0x16,ip(2)[24]);m.leave();assertEquals(0x17,ip(3)[24]);
    }
    @Test public void shortManualScanDoesNotRetryAfterLeaving(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,x->{});
        run.igmpMode=V3;
        run.iptvScan=new IptvScanJob(IptvScan.parse(GROUP,GROUP,"1234","200"),0);
        long[] time={0};
        new IptvScanSession((b,t)->{time[0]+=t*1000000L;return -1;},out,run,mac,local,()->time[0]).open(new byte[2048]);
        assertEquals(2,sent.size());checkV3(0,4,null);checkV3(1,3,null);
        assertTrue(run.iptvScan.done);
    }
    @Test public void attachedPlaybackClosesSameMembership(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,x->{});
        run.igmpMode=V3;
        run.iptv=new IptvChannel("Тест",GROUP,1234,IptvChannel.Kind.UDP,"","");
        IptvAttach.pump(run,out,mac,local,()->1L);
        assertTrue(run.iptvReport.contains("отправлен IGMPv3"));
        run.igmpMode=V2;
        IptvAttach.halt(run);
        checkV3(0,4,null);checkV3(1,3,null);
    }
    @Test public void sourceFilterRequiresCorrectSender(){
        IptvChannel ch=new IptvChannel("Тест",GROUP,1234,IptvChannel.Kind.UDP,SOURCE,"");
        assertFalse(IptvParse.mismatch(new IptvParse.Udp(local,IptvAddress.parse(GROUP),1,1234,100,128),ch).isEmpty());
        assertEquals("",IptvParse.mismatch(new IptvParse.Udp(IptvAddress.parse(SOURCE),IptvAddress.parse(GROUP),1,1234,100,128),ch));
    }

    @Test public void detachedScanStillSendsLeave(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        run.igmpMode=V3;
        run.iptvScan=new IptvScanJob(IptvScan.parse(GROUP,GROUP,"1234","200"),0);
        IptvScanAttach.pump(run,out,mac,local,()->0);
        run.iptvScan=null;
        IptvScanAttach.pump(run,out,mac,local,()->1);
        assertNull(run.iptvScanAttach);
        checkV3(0,4,null);checkV3(1,3,null);
    }
    @Test public void autoSearchUsesV3AndReleasesLastGroup(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.igmpMode=V3;run.iptvAuto=new IptvAutoJob(0);
        run.iptvAuto.planned.add(new IptvAutoHint(GROUP,1234,"тест",false));
        long[] time={0};
        new IptvAutoSession((b,t)->{time[0]+=t*1000000L;return -1;},out,run,mac,local,()->time[0]).open(new byte[2048]);
        assertTrue(run.iptvAuto.done);
        assertTrue(sent.size()>2);
        for(byte[] b:sent)if(b[23]==2)assertEquals(0x22,b[38]);
        checkV3(sent.size()-2,4,null);checkV3(sent.size()-1,3,null);
    }
}
