package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixClassicTest {
    @Test public void revisionAndChipStaySeparateFromB(){
        assertTrue(AsixClassic.revision("0100"));
        assertFalse(AsixClassic.revision("0200"));
        assertFalse(AsixPort.revision("0100"));
        assertTrue(AsixPort.revision("0200"));
        assertTrue(AsixClassic.chipOk(0x40));
        assertFalse(AsixClassic.chipOk(0x60));
        assertEquals(4,AsixClassic.CHIP_179);
        assertEquals(6,AsixClassic.CHIP_179A);
    }
    @Test public void classicPowerAndRxAreNotB(){
        assertEquals(0x26,AsixClassic.PHYPWR);
        assertEquals(0x33,AsixClassic.CLK);
        assertEquals(0x03AA,AsixClassic.RX_START);
        assertNotEquals(0x31,AsixClassic.PHYPWR);
        assertEquals(7,AsixClassic.BULKIN[0][0]&255);
        assertEquals(0x4f,AsixClassic.BULKIN[0][1]&255);
    }
}
