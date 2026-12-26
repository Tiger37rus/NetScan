package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixGuardTest {
    @Test public void modelUsesRevision(){
        assertEquals("ASIX AX88179B",AsixGuard.model("0200"));
        assertEquals("ASIX AX88179",AsixGuard.model("0100"));
    }
    @Test public void phyStatesAreDistinct(){
        assertEquals("Нет доступа к PHY",AsixGuard.phyStatus(-1,0));
        assertEquals("Ошибка чтения регистра PHY",AsixGuard.phyStatus(2,65535));
        assertEquals(RtlLink.DOWN,AsixGuard.phyStatus(2,0));
        assertEquals("1000 Мбит/с · Full Duplex",AsixGuard.phyStatus(2,0xa400));
    }
    @Test public void liveLinkIsNotReset(){
        assertFalse(AsixGuard.rewriteFirmware(true));
        assertFalse(AsixGuard.powerCyclePhy(true));
        assertTrue(AsixGuard.keepPhyPowered());
    }
    @Test public void downLinkMayPreparePhyOnce(){
        assertTrue(AsixGuard.rewriteFirmware(false));
        assertTrue(AsixGuard.powerCyclePhy(false));
    }
}
