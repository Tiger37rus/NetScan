package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixPhyTest {
    @Test public void physrKeepsLinkAndSpeedApart(){
        assertEquals("1000 Мбит/с · Full Duplex",AsixPhy.physr(0xa400));
        assertEquals(RtlLink.DOWN,AsixPhy.physr(0));
        assertEquals("Линк не установлен · признаки скорости есть",AsixPhy.physr(0x9000));
        assertEquals("Линк не установлен · признаки скорости есть",AsixPhy.physr(0x6000));
    }
    @Test public void autonegClearsPowerDown(){
        assertEquals(0x1200,AsixPhy.restartAutoneg(0x0800));
        assertEquals(0x1200,AsixPhy.restartAutoneg(0x0000));
        assertTrue(AsixPhy.linked(0x0004));
        assertFalse(AsixPhy.linked(0));
        assertTrue(AsixPhy.needsPower(0));
        assertFalse(AsixPhy.needsPower(0x02));
    }
}
