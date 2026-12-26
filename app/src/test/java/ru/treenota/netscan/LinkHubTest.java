package ru.treenota.netscan;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class LinkHubTest {
    @After public void clean(){
        LinkHub.lastJournal="";
        LinkHub.set(LinkState.idle());
        LinkHub.stopRequested=false;
        UsbOwner.reset();
    }
    @Test public void noteStampsEventTime(){
        LinkHub.note("USB detach");
        assertTrue(LinkHub.lastJournal.matches("(?s).*[0-9]{2}:[0-9]{2}:[0-9]{2} · [0-9]+ мс · s[0-9]+ · USB detach\\n"));
    }
    @Test public void haltDuringHoldReleasesOwner(){
        assertTrue(UsbOwner.acquire("link"));
        Halt halt=new Halt();
        assertTrue(halt.begin("DHCP"));
        assertFalse(halt.begin("повтор"));
        UsbOwner.release("link");
        assertFalse(UsbOwner.busy());
        assertTrue(UsbOwner.acquire("link"));
        UsbOwner.release("link");
    }
    @Test public void lateSessionIsIgnored(){
        int first=LinkHub.nextSession();
        int second=LinkHub.nextSession();
        assertFalse(LinkClock.sameSession(first,LinkHub.generation));
        assertTrue(LinkClock.sameSession(second,LinkHub.generation));
    }
    @Test public void backgroundHoldKeepsService(){
        LinkHub.set(new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.DHCP,"","","192.168.1.205","","1000 Мбит/с","",0,1000,0,0,true,true,false,false,false));
        assertTrue(LinkHub.keepsActivity());
        assertTrue(LinkHub.snapshot().detail(1000+64000).contains("1:04"));
        LinkHub.set(LinkState.idle());
        assertFalse(LinkHub.keepsActivity());
        assertTrue(LinkHub.snapshot().detail(2000).isEmpty() || !LinkHub.snapshot().detail(2000).contains("1:04"));
    }
    @Test public void absentUsbDoesNotClaimPhysicalUnplug(){
        assertEquals("USB-адаптер недоступен",UsbSight.text(UsbSight.State.DETACHED));
        assertFalse(UsbSight.text(UsbSight.State.USB_ABSENT).contains("физически"));
    }
}
