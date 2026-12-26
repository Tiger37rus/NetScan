package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsbReadTest {
    @Test public void timeoutIsNotImmediateMiss(){
        assertFalse(UsbRead.immediateMiss(-1,300_000_000L));
        assertTrue(UsbRead.immediateMiss(-1,1_000_000L));
        assertFalse(UsbRead.immediateMiss(64,1_000_000L));
    }
    @Test public void missingDeviceIsSeparateFromEmptyRead(){
        assertTrue(UsbRead.lostDevice(false));
        assertFalse(UsbRead.lostDevice(true));
    }
}
