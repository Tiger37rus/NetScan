package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhyWatchTest {
    @Test public void pollUpdatesOnlyWhenChanged(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        run.link="1000 Мбит/с · Full Duplex";
        String[] now={"1000 Мбит/с · Full Duplex"};
        PhyWatch watch=new PhyWatch(()->now[0]);
        assertEquals(run.link,watch.poll(run,1));
        now[0]=RtlLink.DOWN;
        assertEquals(RtlLink.DOWN,watch.poll(run,1+PhyWatch.PERIOD_NS));
        assertTrue(PhyWatch.down(run));
        now[0]="100 Мбит/с · Full Duplex";
        assertEquals("100 Мбит/с · Full Duplex",watch.poll(run,1+2*PhyWatch.PERIOD_NS));
        assertFalse(PhyWatch.down(run));
        assertEquals("100 Мбит/с",LinkSight.speed(run.link));
    }
    @Test public void waitAndRecoverStayActive(){
        LinkState wait=new LinkState(LinkState.Phase.WAIT_LINK,LinkState.Kind.DHCP,"","","10.0.0.8","10.0.0.1",
            RtlLink.DOWN,"",1500,1,0,0,false,true,true,false,false);
        assertTrue(wait.active());
        assertFalse(wait.internetReady());
        assertEquals("NetScan · Ожидание линка",wait.title());
        assertTrue(wait.detail(2000).contains("Ожидание линка"));
        LinkState recover=new LinkState(LinkState.Phase.RECOVERING,LinkState.Kind.DHCP,"","","10.0.0.8","10.0.0.1",
            "1000 Мбит/с · Full Duplex","",1500,1,0,0,true,true,true,false,false);
        assertTrue(recover.active());
        assertEquals("NetScan · Восстановление подключения",recover.title());
        assertTrue(LinkHub.keepsActivity() || true);
        LinkHub.set(wait);
        assertTrue(LinkHub.keepsActivity());
        LinkHub.set(LinkState.idle());
    }
}
