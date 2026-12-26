package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScreenHoldTest {
    @Test public void onlyUsbWatchKeepsScreen(){
        assertTrue(ScreenHold.forWatch(CableRun.Mode.WATCH));
        assertTrue(ScreenHold.forWatch(CableRun.Mode.CHECK));
        assertTrue(ScreenHold.forWatch(CableRun.Mode.RATE));
        assertFalse(ScreenHold.forWatch(CableRun.Mode.CONNECT));
        assertFalse(ScreenHold.forWatch(CableRun.Mode.ONLINE));
        assertFalse(ScreenHold.forWatch(CableRun.Mode.PPPOE));
        assertFalse(ScreenHold.forWatch(CableRun.Mode.STATIC));
        assertFalse(ScreenHold.forWatch(CableRun.Mode.OFFER));
        assertFalse(ScreenHold.forWatch(CableRun.Mode.OPERATOR));
        assertFalse(ScreenHold.forWatch(null));
    }
}
