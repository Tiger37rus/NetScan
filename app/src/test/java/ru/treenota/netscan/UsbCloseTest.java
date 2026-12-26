package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsbCloseTest {
    @Test public void userStopSkipsProbeAndRestore(){
        assertFalse(UsbClose.probeBeforeRelease(true,false));
        assertFalse(UsbClose.restoreRegisters(true,false,false));
        assertFalse(UsbClose.usbGoneMessage(true,false,true));
    }
    @Test public void haltSkipsProbeEvenIfPhyWouldFail(){
        assertFalse(UsbClose.probeBeforeRelease(false,true));
        assertFalse(UsbClose.restoreRegisters(false,true,true));
        assertFalse(UsbClose.usbGoneMessage(false,true,true));
    }
    @Test public void idleCloseStillProbesPhy(){
        assertTrue(UsbClose.probeBeforeRelease(false,false));
        assertTrue(UsbClose.restoreRegisters(false,false,false));
        assertTrue(UsbClose.usbGoneMessage(false,false,true));
        assertFalse(UsbClose.restoreRegisters(false,false,true));
    }
    @Test public void hungTransferEndsWhenStopRequested() throws Exception {
        UsbOwner.reset();
        assertTrue(UsbOwner.acquire("link"));
        LinkHub.stopRequested=false;
        LinkHub.haltIo=false;
        Thread worker=new Thread(()->{
            while(!LinkHub.stopRequested && !LinkHub.haltIo){
                try{Thread.sleep(20);}catch(InterruptedException e){return;}
            }
        },"usb-hang");
        worker.start();
        Thread.sleep(40);
        assertTrue(worker.isAlive());
        LinkHub.stopRequested=true;
        LinkHub.haltIo=true;
        worker.join(1000);
        assertFalse(worker.isAlive());
        assertFalse(UsbClose.probeBeforeRelease(LinkHub.stopRequested,LinkHub.haltIo));
        UsbOwner.release("link");
        UsbOwner.release("link");
        assertTrue(UsbOwner.acquire("link"));
        UsbOwner.release("link");
        LinkHub.stopRequested=false;
        LinkHub.haltIo=false;
    }
    @Test public void repeatedStopAndReconnect(){
        UsbOwner.reset();
        for(int i=0;i<10;i++){
            assertTrue(UsbOwner.acquire("link"));
            assertFalse(UsbOwner.acquire("diag"));
            LinkHub.stopRequested=true;
            assertFalse(UsbClose.probeBeforeRelease(true,true));
            UsbOwner.release("link");
            LinkHub.stopRequested=false;
            LinkHub.haltIo=false;
            assertTrue(UsbOwner.acquire("link"));
            UsbOwner.release("link");
        }
        assertFalse(UsbOwner.busy());
    }
    @Test public void ownedDhcpStopNeverCallsReleaseInterface(){
        StringBuilder calls=new StringBuilder();
        UsbClose.finish(true,true,true,()->fail("releaseInterface"),()->calls.append("close"));
        assertEquals("close",calls.toString());
    }
    @Test public void borrowedHandleRemainsOpen(){
        StringBuilder calls=new StringBuilder();
        UsbClose.finish(false,true,true,()->calls.append("release"),()->fail("close"));
        assertEquals("release",calls.toString());
    }
    @Test public void normalExitAndPppKeepReleaseOrder(){
        for(boolean dhcp:new boolean[]{true,false}){
            StringBuilder calls=new StringBuilder();
            UsbClose.finish(true,dhcp,!dhcp,()->calls.append("R"),()->calls.append("C"));
            assertEquals("RC",calls.toString());
        }
    }
}
