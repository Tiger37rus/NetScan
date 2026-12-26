package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class HaltTest {
    @Test public void secondCallDoesNotRestart(){
        Halt halt=new Halt();
        assertTrue(halt.begin("USB detach"));
        assertFalse(halt.begin("повтор"));
        assertTrue(halt.started());
        assertEquals("USB detach",halt.reason());
        halt.reset();
        assertTrue(halt.begin("DHCP"));
    }
}
