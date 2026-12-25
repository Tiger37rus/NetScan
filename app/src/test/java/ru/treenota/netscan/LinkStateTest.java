package ru.treenota.netscan;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class LinkStateTest {
    @After public void clean(){UsbOwner.reset();LinkHub.set(LinkState.idle());}
    @Test public void internetRequiresConfirmation(){
        LinkState onlyIp=new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.PPPOE,"RDP","","10.0.0.9","1.1.1.1",
            "1000 Мбит/с","",1492,1,0,0,true,true,true,false,false);
        assertFalse(onlyIp.internetReady());
        assertTrue(onlyIp.detail(2000).contains("не включён"));
        LinkState path=new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.PPPOE,"RDP","","10.0.0.9","1.1.1.1",
            "1000 Мбит/с","",1492,1,10,20,true,true,true,true,false);
        assertFalse(path.internetReady());
        assertTrue(path.detail(2000).contains("ещё не подтверждён"));
        LinkState ready=new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.PPPOE,"RDP","","10.0.0.9","1.1.1.1",
            "1000 Мбит/с","",1492,1,10,20,true,true,true,true,true);
        assertTrue(ready.internetReady());
        assertEquals("NetScan · PPPoE подключено",NotifyText.title(ready));
        assertTrue(NotifyText.persistent(ready));
        assertFalse(NotifyText.body(ready,2000).toLowerCase().contains("пароль"));
    }
    @Test public void usbOwnerIsExclusive(){
        assertTrue(UsbOwner.acquire("diag"));
        assertFalse(UsbOwner.acquire("link"));
        UsbOwner.release("diag");
        assertTrue(UsbOwner.acquire("link"));
        UsbOwner.release("link");
    }
    @Test public void activityDoesNotOwnBackgroundSession(){
        LinkHub.set(new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.PPPOE,"RDP","","10.0.0.9","","",
            "",1492,1,0,0,true,true,true,true,false));
        assertTrue(LinkHub.keepsActivity());
        LinkHub.set(LinkState.idle());
        assertFalse(LinkHub.keepsActivity());
    }
    @Test public void titlesForHoldModes(){
        assertEquals("NetScan · DHCP подключено",new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.DHCP,"","","10.0.0.2","","","",0,1,0,0,true,true,false,false,false).title());
        assertEquals("NetScan · Статический IP",new LinkState(LinkState.Phase.CONNECTED,LinkState.Kind.STATIC,"Дом","","10.0.0.3","","","",0,1,0,0,true,true,false,false,false).title());
        assertEquals("NetScan · Подключение…",new LinkState(LinkState.Phase.CONNECTING,LinkState.Kind.PPPOE,"","","","","","",0,1,0,0,false,false,false,false,false).title());
        assertEquals("NetScan · Ошибка подключения",new LinkState(LinkState.Phase.ERROR,LinkState.Kind.PPPOE,"","","","","","отказ",0,1,0,0,false,false,false,false,false).title());
        assertFalse(NotifyText.persistent(LinkState.idle()));
        assertEquals("Отключиться",NotifyText.STOP);
    }
    @Test public void linkLostDoesNotLookConnected(){
        LinkState lost=new LinkState(LinkState.Phase.LINK_LOST,LinkState.Kind.PPPOE,"","","","","","USB-адаптер отключён.",0,1,0,0,false,false,false,false,false);
        assertFalse(lost.active());
        assertFalse(lost.internetReady());
        assertTrue(lost.title().contains("USB"));
    }
}
