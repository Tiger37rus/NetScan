package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsbReleaseGateTest {
    @Test public void secondReleaseIsRefused(){
        UsbReleaseGate gate=new UsbReleaseGate();
        assertTrue(gate.begin());
        assertTrue(gate.released());
        assertFalse(gate.begin());
        assertTrue(gate.released());
    }
    @Test public void cancelDoesNotTreatTimeoutAsFinishedQueue(){
        AsixAsyncRxTest.FakePipe pipe=new AsixAsyncRxTest.FakePipe(4);
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        assertTrue(rx.prime());
        assertEquals(4,rx.active());
        rx.cancelAndClose();
        assertTrue(rx.cancelComplete);
        assertEquals(0,rx.active());
        assertTrue(rx.cancelReport().contains("Все запросы завершены до закрытия · да"));
    }
}
