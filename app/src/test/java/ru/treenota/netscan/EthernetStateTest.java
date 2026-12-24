package ru.treenota.netscan;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class EthernetStateTest {
    private final List<String> none = Collections.emptyList();
    private final List<String> ip = Arrays.asList("192.0.2.2/24", "2001:db8::2/64");

    @org.junit.Test public void filters() {
        for (int bits=0; bits<32; bits++) {
            boolean accepted = EthernetState.accepts((bits&1)!=0, (bits&2)!=0, (bits&4)!=0,
                    (bits&8)!=0, (bits&16)!=0);
            assertTrue(accepted == (bits==3));
        }
    }

    @org.junit.Test public void lifecycle() {
        EthernetState<String> s = new EthernetState<>();
        String empty = s.display();
        assertFalse(s.hasEthernet());
        s.update("a","wlan0",ip,none,none);
        assertEquals(empty, s.display());
        s.capabilities("a",true);
        assertTrue(s.hasEthernet());
        s.update("a","eth0",ip,Arrays.asList("192.0.2.1"),Arrays.asList("192.0.2.3"));
        assertTrue(s.display().contains("2001:db8::2/64"));
        assertTrue(s.display().contains("Шлюз: 192.0.2.1"));
        assertTrue(s.display().contains("DNS: 192.0.2.3"));
        assertEquals("Сетей Ethernet в Android: 1",s.summary());
        String previous = s.display();
        s.capabilities("a",true);
        assertTrue(s.hasEthernet());
        assertEquals(previous,s.display());
        s.capabilities("b",true);
        s.update("b","eth1",none,none,none);
        assertTrue(s.display().contains("eth1\nIP: нет данных"));
        s.lost("a");
        s.update("a","eth0",ip,none,none);
        assertTrue(!s.display().contains("192.0.2"));
        assertTrue(s.display().contains("eth1"));
        s.capabilities("b",false);
        assertFalse(s.hasEthernet());
        assertEquals(empty,s.display());
    }
}
