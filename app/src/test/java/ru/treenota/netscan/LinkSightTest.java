package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class LinkSightTest {
    @Test public void physicalLinkIsIndependentFromMissingSystemEthernet(){
        String link="1000 Мбит/с · Full Duplex";
        assertTrue(LinkSight.physicalUp(link));
        assertEquals("Линк активен",LinkSight.physicalState(link));
        assertEquals("1000 Мбит/с",LinkSight.speed(link));
        assertEquals("Full Duplex",LinkSight.duplex(link));
        assertFalse(LinkSight.contradicts("Ethernet-линк установлен", "Линк активен"));
        assertTrue(LinkSight.contradicts("Ethernet-линк отсутствует","Линк активен · 1000 Мбит/с · Full Duplex"));
    }
    @Test public void missingPhysicalLinkIsSeparate(){
        assertTrue(LinkSight.physicalDown(RtlLink.DOWN));
        assertEquals("Нет линка",LinkSight.physicalState(RtlLink.DOWN));
        assertFalse(LinkSight.physicalUp(""));
    }
}
