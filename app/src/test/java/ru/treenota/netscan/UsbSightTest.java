package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsbSightTest {
    @Test public void separatesUsbAndLink(){
        assertEquals(UsbSight.State.USB_ABSENT,UsbSight.of(false,false,false,""));
        assertEquals(UsbSight.State.NO_PERMISSION,UsbSight.of(true,false,false,""));
        assertEquals(UsbSight.State.NO_LINK,UsbSight.of(true,true,false,RtlLink.DOWN));
        assertEquals(UsbSight.State.LINK_UP,UsbSight.of(true,true,false,"1000 Мбит/с · Full Duplex"));
        assertEquals(UsbSight.State.DETACHED,UsbSight.of(true,true,true,"1000 Мбит/с · Full Duplex"));
        assertTrue(UsbSight.text(UsbSight.State.NO_LINK).contains("линк отсутствует"));
        assertFalse(UsbSight.text(UsbSight.State.NO_LINK).contains("отключено"));
        assertTrue(UsbSight.text(UsbSight.State.DETACHED).contains("недоступен"));
        assertFalse(UsbSight.text(UsbSight.State.DETACHED).contains("физически"));
    }
}
