package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsbOwnerTest {
    @Test public void releaseAllowsReconnect(){
        UsbOwner.reset();
        assertTrue(UsbOwner.acquire("link"));
        assertFalse(UsbOwner.acquire("diag"));
        UsbOwner.release("link");
        UsbOwner.release("link");
        assertTrue(UsbOwner.acquire("link"));
        UsbOwner.release("diag");
        assertTrue(UsbOwner.heldBy("link"));
        UsbOwner.release("link");
        assertFalse(UsbOwner.busy());
    }
}
