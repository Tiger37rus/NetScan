package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixPortTest {
    @Test public void revisionIsAx88179BOnly(){
        assertTrue(AsixPort.revision("0200"));
        assertFalse(AsixPort.revision("0100"));
        assertEquals(6,AsixFrame.chip(0x60));
        assertEquals("Синхронный (BulkTransfer)",AsixPort.rxModeText(false));
    }
}
