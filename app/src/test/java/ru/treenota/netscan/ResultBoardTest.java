package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class ResultBoardTest {
    @Test public void sectionsKeepIndependentResults(){
        ResultBoard board=new ResultBoard();
        board.put(ResultBoard.HOME,"usb1","DHCP home","10:00");
        board.put(ResultBoard.NET,"usb1","PPPoE net","10:01");
        board.put(ResultBoard.ENGINEER,"usb1","PHY","10:02");
        assertEquals("DHCP home",board.visible(ResultBoard.HOME,"usb1"));
        assertEquals("PPPoE net",board.visible(ResultBoard.NET,"usb1"));
        assertEquals("PHY",board.visible(ResultBoard.ENGINEER,"usb1"));
        assertNull(board.visible(ResultBoard.SETTINGS,"usb1"));
        assertNull(board.visible(ResultBoard.CHECKS,"usb1"));
    }

    @Test public void originFollowsLaunchSection(){
        assertEquals(ResultBoard.HOME,ResultBoard.origin("OPERATOR",false));
        assertEquals(ResultBoard.HOME,ResultBoard.origin("OFFER",false));
        assertEquals(ResultBoard.NET,ResultBoard.origin("AUTH",false));
        assertEquals(ResultBoard.NET,ResultBoard.origin("CONNECT",false));
        assertEquals(ResultBoard.ENGINEER,ResultBoard.origin("OFFER",true));
        assertEquals(ResultBoard.ENGINEER,ResultBoard.origin("USB_RATE",false));
        assertEquals(ResultBoard.CHECKS,ResultBoard.origin("IPTV",false));
        assertFalse(ResultBoard.showsResults(ResultBoard.SETTINGS));
    }

    @Test public void closeHidesOnlyThatCard(){
        ResultBoard board=new ResultBoard();
        board.put(ResultBoard.HOME,"usb1","home","10:00");
        board.put(ResultBoard.NET,"usb1","net","10:01");
        board.close(ResultBoard.HOME,"usb1");
        assertNull(board.visible(ResultBoard.HOME,"usb1"));
        assertTrue(board.closed(ResultBoard.HOME,"usb1"));
        assertEquals("net",board.visible(ResultBoard.NET,"usb1"));
        board.put(ResultBoard.HOME,"usb1","home2","10:03");
        assertEquals("home2",board.visible(ResultBoard.HOME,"usb1"));
        assertFalse(board.closed(ResultBoard.HOME,"usb1"));
    }

    @Test public void adapterChangeClearsOldCards(){
        ResultBoard board=new ResultBoard();
        board.put(ResultBoard.HOME,"old","старый","10:00");
        board.clearDevice("old");
        assertNull(board.visible(ResultBoard.HOME,"old"));
        board.put(ResultBoard.HOME,"new","новый","10:01");
        assertEquals("новый",board.visible(ResultBoard.HOME,"new"));
    }
}
