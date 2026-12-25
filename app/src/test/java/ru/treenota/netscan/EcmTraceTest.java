package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class EcmTraceTest {
    @Test public void actualTransfers(){
        EcmTrace t=new EcmTrace();
        byte[] q=Dhcp.discover();t.sent(q,q.length);t.sent(q,-1);
        Dhcp.put(q,34,67);Dhcp.put(q,36,68);t.received(q,q.length,200,0);
        byte[] p=PppoeDiscovery.request(new byte[]{2,1,1,1,1,2});
        t.sent(p,p.length);p[15]=7;t.received(p,p.length,200,0);
        Dhcp.put(p,12,0x8100);Dhcp.put(p,16,0x8863);p[19]=7;
        t.received(p,p.length,200,0);
        t.received(p,-1,200,100);t.received(p,-1,200,200000000);
        assertEquals(2,t.writes);assertEquals(1,t.shortWrites);
        assertEquals(1,t.discover);assertEquals(1,t.padi);
        assertEquals(3,t.reads);assertEquals(1,t.dhcp);assertEquals(2,t.pado);
        assertEquals(1,t.vlan);assertEquals(2,t.empty);assertEquals(1,t.fast);
    }
    @Test public void truncated(){
        EcmTrace t=new EcmTrace();
        for(int i=0;i<64;i++){
            byte[] b=new byte[i];
            if(i>=14)Dhcp.put(b,12,0x8100);
            t.received(b,i,1,0);
        }
        assertEquals(0,t.pado);assertEquals(0,t.dhcp);
    }
    private EcmTrial.Input fake(String text,int n){
        return new EcmTrial.Input(){
            public int read(byte[] b,int timeout){return n;}
            public String summary(){return text;}
        };
    }
    @Test public void pppAfterDhcpTimeout(){
        CableRun run=new CableRun(CableRun.Mode.OPERATOR,s->{});
        EcmTrial.Input both=EcmTrace.combined(fake("DHCP",0),fake("PADO",60),run);
        assertEquals(60,both.read(new byte[64],5000));
        assertEquals("DHCP\nPADO",both.summary());
    }
    @Test public void operatorScanKeepsGoingAfterEmptyDhcp(){
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.OPERATOR,s->{});
        run.link="1000 Мбит/с · Full Duplex";
        Dhcp dhcp=new Dhcp((b,t)->{time[0]+=t*1000000L;return -1;},q->q.length,run,new byte[]{2,1,2,3,4,5},()->time[0]);
        PppoeDiscovery ppp=new PppoeDiscovery((b,t)->{time[0]+=t*1000000L;return -1;},q->q.length,run,new byte[]{2,1,2,3,4,5},()->time[0]);
        OperatorScan scan=new OperatorScan(dhcp,ppp,run);
        scan.read(new byte[2048],400);
        assertTrue(scan.summary().contains("Оператор не определён"));
        assertTrue(scan.summary().contains("1000 Мбит/с"));
        assertTrue(scan.summary().contains("Аренда не запрашивалась"));
        assertFalse(scan.summary().contains("независимые признаки"));
    }
    @Test public void stopBetweenChecks(){
        CableRun run=new CableRun(CableRun.Mode.OPERATOR,s->{});
        run.cancel();
        EcmTrial.Input both=EcmTrace.combined(fake("stop",0),(b,t)->{throw new AssertionError();},run);
        assertEquals(0,both.read(new byte[64],5000));
    }
}
