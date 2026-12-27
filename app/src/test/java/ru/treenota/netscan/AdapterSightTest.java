package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AdapterSightTest {
    @Test public void statesStayDistinct(){
        assertEquals(AdapterSight.State.USB_ABSENT,AdapterSight.of(false,false,false,null));
        assertEquals(AdapterSight.State.USB_UNAVAILABLE,AdapterSight.of(false,false,true,null));
        assertEquals(AdapterSight.State.NEED_PERMISSION,AdapterSight.of(true,false,false,null));
        assertEquals(AdapterSight.State.NO_LINK,AdapterSight.of(true,true,false,RtlLink.DOWN));
        assertEquals(AdapterSight.State.LINK_UP,AdapterSight.of(true,true,false,"1000 Мбит/с · Full Duplex"));
        assertEquals("USB-адаптер не подключён",AdapterSight.text(AdapterSight.State.USB_ABSENT));
        assertEquals("Требуется разрешение Android",AdapterSight.text(AdapterSight.State.NEED_PERMISSION));
        assertFalse(AdapterSight.mixesSystemEthernet(AdapterSight.text(AdapterSight.State.NO_LINK)));
        assertEquals("Нет линка",LinkSight.speed(RtlLink.DOWN));
        assertFalse(LinkSight.physicalUp(RtlLink.DOWN));
    }
}
