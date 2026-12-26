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
        assertEquals("Линк не установлен · признаки скорости есть",AsixGuard.phyStatus(2,0x9000));
        assertEquals("1000 Мбит/с · Full Duplex",AsixGuard.phyStatus(2,0xa400));
    }
    @Test public void liveLinkIsNotReset(){
        assertFalse(AsixGuard.rewriteFirmware(true));
        assertFalse(AsixGuard.powerCyclePhy(true));
        assertTrue(AsixGuard.keepPhyPowered());
    }
    @Test public void downLinkDoesNotPowerCycle(){
        assertFalse(AsixGuard.rewriteFirmware(false));
        assertFalse(AsixGuard.powerCyclePhy(false));
    }
    @Test public void networkWaitsForLink(){
        assertTrue(AsixGuard.networkAllowed("1000 Мбит/с · Full Duplex"));
        assertFalse(AsixGuard.networkAllowed(RtlLink.DOWN));
        assertFalse(AsixGuard.networkAllowed("Линк не установлен · признаки скорости есть"));
        assertFalse(AsixGuard.claimWrites(true));
        assertTrue(AsixGuard.claimWrites(false));
    }
}
