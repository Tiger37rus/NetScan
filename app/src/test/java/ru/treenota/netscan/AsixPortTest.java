package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixPortTest {
    @Test public void official179aReceiveSettings(){
        assertEquals(0x01AA,AsixPort.RX_START);
        assertEquals(0x67,AsixPort.COE_ON);
        assertEquals(0xB5,AsixPort.CDC_DELAY);
        assertEquals(0x6D,AsixPort.RX_STATUS_CDC);
        assertEquals(0xC0,AsixPort.RX_DATA_CDC);
        assertArrayEquals(new byte[]{0x78,0x70,0},AsixPort.RX_CDC_GIGA);
        assertArrayEquals(new byte[]{(byte)0xfa,0x70,(byte)0xff},AsixPort.RX_CDC_10M);
        assertTrue(AsixPort.revision("0200"));
        assertFalse(AsixPort.revision("0100"));
    }
}
