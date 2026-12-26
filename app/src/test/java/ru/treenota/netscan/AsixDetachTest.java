package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixDetachTest {
    @Test public void officialEnableAndDisableValues(){
        assertEquals(0x0501,AsixDetach.value(true));
        assertEquals(0x0500,AsixDetach.value(false));
        assertTrue(AsixDetach.writeOk(0));
        assertFalse(AsixDetach.writeOk(-1));
        assertTrue(AsixDetach.writeText(0).contains("rc=0"));
        assertTrue(AsixDetach.readText(-1,0).contains("только для записи"));
    }
}
