package ru.treenota.netscan;
import org.junit.Test;
import java.time.LocalTime;
import static org.junit.Assert.*;

public class LinkClockTest {
    @Test public void durationUsesSuppliedClock(){
        assertEquals("0:00",LinkClock.duration(0,5000));
        assertEquals("1:04",LinkClock.duration(1000,65000));
        assertEquals("1:00",LinkClock.duration(10_000,70_000));
    }
    @Test public void stampKeepsEventTime(){
        String line=LinkClock.stamp(LocalTime.of(18,27,28),"USB detach");
        assertTrue(line.startsWith("18:27:28"));
        assertTrue(line.contains("USB detach"));
        assertFalse(line.contains("18:28:08"));
    }
    @Test public void eventKeepsMonoAndSession(){
        String line=LinkClock.event(LocalTime.of(19,59,45),225415164L,12,"USB detach");
        assertTrue(line.contains("19:59:45"));
        assertTrue(line.contains("225415164 мс"));
        assertTrue(line.contains("s12"));
        assertTrue(line.contains("USB detach"));
    }
    @Test public void lateCallbackIsRejected(){
        assertTrue(LinkClock.sameSession(3,3));
        assertFalse(LinkClock.sameSession(2,3));
        assertFalse(LinkClock.sameSession(0,3));
    }
}
