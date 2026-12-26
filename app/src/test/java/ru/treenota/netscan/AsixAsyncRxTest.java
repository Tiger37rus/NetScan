package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixAsyncRxTest {
    @Test public void defaultReceiveModeIsSynchronous(){
        assertFalse(LinkHub.asyncRx);
        assertEquals("Синхронный (BulkTransfer)",AsixPort.rxModeText(false));
        assertEquals("Асинхронный (UsbRequest)",AsixPort.rxModeText(true));
    }
    @Test public void queuedRequestsCompleteAndCountBytes(){
        FakePipe pipe=new FakePipe();
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(4,packet.bytes);
        assertTrue(rx.queuedCount>=4);
        assertEquals(1,rx.completed);
        assertEquals(4,rx.bytes);
        assertEquals(0,rx.queueErrors);
        rx.cancelAndClose();
        assertTrue(rx.cancelMs>=0);
        assertTrue(pipe.cancelled);
        assertTrue(pipe.closed);
    }
    @Test public void waitTimeoutIsBoundedAndCounted(){
        FakePipe pipe=new FakePipe();
        pipe.timeout=true;
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        long started=System.nanoTime();
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(AsixAsyncRx.TIMEOUT,packet.status);
        assertEquals(1,rx.waitTimeouts);
        assertEquals(20,pipe.lastTimeout);
        assertTrue((System.nanoTime()-started)<1_000_000_000L);
        rx.cancelAndClose();
    }
    @Test public void queueFailureIsCounted(){
        FakePipe pipe=new FakePipe();
        pipe.failQueue=true;
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(AsixAsyncRx.ERROR,packet.status);
        assertTrue(rx.queueErrors>0);
        rx.cancelAndClose();
    }
    @Test public void haltCancelsWithoutDeclaringUsbFree(){
        FakePipe pipe=new FakePipe();
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=true;
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(AsixAsyncRx.HALT,packet.status);
        rx.cancelAndClose();
        assertTrue(pipe.cancelled);
        LinkHub.haltIo=false;
    }
    @Test public void cancelDrainUsesTimeout(){
        FakePipe pipe=new FakePipe();
        pipe.timeout=true;
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        rx.cancelAndClose();
        assertEquals(200,pipe.lastTimeout);
        assertTrue(pipe.closed);
    }
    static final class FakePipe implements AsixAsyncRx.Pipe {
        boolean failQueue,timeout,cancelled,closed;
        int lastTimeout=-1,next;
        final byte[][] data=new byte[AsixAsyncRx.SLOTS][8];
        public boolean queue(int slot){
            if(failQueue)return false;
            data[slot][0]=1;data[slot][1]=2;data[slot][2]=3;data[slot][3]=4;
            return true;
        }
        public int waitDone(int timeoutMs){
            lastTimeout=timeoutMs;
            if(cancelled || timeout)return AsixAsyncRx.TIMEOUT;
            return next++%AsixAsyncRx.SLOTS;
        }
        public int received(int slot){return 4;}
        public byte[] data(int slot){return data[slot];}
        public void cancelAll(){cancelled=true;}
        public void closeAll(){closed=true;}
    }
}
