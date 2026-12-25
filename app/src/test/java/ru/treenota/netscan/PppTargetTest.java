package ru.treenota.netscan;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class PppTargetTest {
    private PppoeDiscovery.Seen ac(String name,String mac){
        return new PppoeDiscovery.Seen(name,name,"",mac,4);
    }
    @Test public void autoTakesFirst(){
        PppTarget.Decision d=PppTarget.choose(
            Arrays.asList(ac("RDP","02:00:00:00:00:01"),ac("BRAS","02:00:00:00:00:02")),
            new PppTarget(PppTarget.Mode.AUTO,"BRAS","02:00:00:00:00:02"));
        assertEquals("RDP",d.chosen.rawName);
        assertFalse(d.blocked);
        assertEquals("",d.notice);
    }
    @Test public void preferredFallsBackWithNotice(){
        PppTarget.Decision d=PppTarget.choose(
            Arrays.asList(ac("RDP","02:00:00:00:00:01")),
            new PppTarget(PppTarget.Mode.PREFERRED,"MISSING","02:00:00:00:00:09"));
        assertEquals("RDP",d.chosen.rawName);
        assertFalse(d.blocked);
        assertTrue(d.notice.contains("не ответил"));
        assertTrue(d.notice.contains("02:00:00:00:00:01"));
    }
    @Test public void preferredMatchesNameAndMac(){
        PppTarget.Decision d=PppTarget.choose(
            Arrays.asList(ac("RDP","02:00:00:00:00:01"),ac("RDP","02:00:00:00:00:02")),
            new PppTarget(PppTarget.Mode.PREFERRED,"RDP","02:00:00:00:00:02"));
        assertEquals("02:00:00:00:00:02",d.chosen.mac);
        assertEquals("",d.notice);
    }
    @Test public void manualDoesNotSubstitute(){
        PppTarget.Decision d=PppTarget.choose(
            Arrays.asList(ac("RDP","02:00:00:00:00:01")),
            new PppTarget(PppTarget.Mode.MANUAL,"RDP","02:00:00:00:00:09"));
        assertNull(d.chosen);
        assertTrue(d.blocked);
        assertTrue(d.notice.contains("Автоматическая замена не выполнялась"));
    }
    @Test public void sameNameNeedsMac(){
        PppTarget.Decision d=PppTarget.choose(
            Arrays.asList(ac("RDP","02:00:00:00:00:01"),ac("RDP","02:00:00:00:00:02")),
            new PppTarget(PppTarget.Mode.MANUAL,"RDP",""));
        assertTrue(d.blocked);
        assertTrue(d.notice.contains("MAC"));
    }
    @Test public void emptyListIsBlocked(){
        PppTarget.Decision d=PppTarget.choose(Collections.emptyList(),new PppTarget(PppTarget.Mode.AUTO,"",""));
        assertTrue(d.blocked);
    }
}
