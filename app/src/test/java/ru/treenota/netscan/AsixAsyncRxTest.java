package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixAsyncRxTest {
    @Test public void defaultReceiveModeIsSynchronous(){
        assertFalse(LinkHub.asyncRx);
        assertFalse(LinkHub.rxRecover);
        assertEquals(4,AsixRxDepth.DEFAULT);
        assertEquals("Синхронный (BulkTransfer)",AsixPort.rxModeText(false));
        assertEquals("Асинхронный (UsbRequest)",AsixPort.rxModeText(true));
    }
    @Test public void queuedRequestsCompleteAndCountBytes(){
        FakePipe pipe=new FakePipe(4);
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(4,packet.bytes);
        assertTrue(rx.queuedCount>=4);
        assertEquals(4,rx.active());
        assertEquals(1,rx.completed);
        assertEquals(4,rx.bytes);
        assertEquals(0,rx.queueErrors);
        packet.data[0]=9;
        assertEquals(1,pipe.data[0][0]);
        rx.cancelAndClose();
        assertTrue(rx.cancelMs>=0);
        assertTrue(pipe.cancelled);
        assertTrue(pipe.closed);
        assertEquals(0,rx.active());
    }
    @Test public void waitTimeoutIsBoundedAndCounted(){
        FakePipe pipe=new FakePipe(4);
        pipe.timeout=true;
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        long started=System.nanoTime();
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(AsixAsyncRx.TIMEOUT,packet.status);
        assertEquals(1,rx.waitTimeouts);
        assertTrue(rx.waitCalls>=1);
        assertTrue(rx.waitMs>=15);
        assertTrue(pipe.lastTimeout>=1 && pipe.lastTimeout<=20);
        assertFalse(AsixRxRecover.timeoutIsUsbFailure());
        assertTrue((System.nanoTime()-started)<1_000_000_000L);
        rx.cancelAndClose();
    }
    @Test public void queueFailureIsCounted(){
        FakePipe pipe=new FakePipe(4);
        pipe.failQueue=true;
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(AsixAsyncRx.ERROR,packet.status);
        assertTrue(rx.queueErrors>0);
        rx.cancelAndClose();
    }
    @Test public void haltCancelsWithoutDeclaringUsbFree(){
        FakePipe pipe=new FakePipe(4);
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=true;
        AsixAsyncRx.Packet packet=rx.take(20);
        assertEquals(AsixAsyncRx.HALT,packet.status);
        rx.cancelAndClose();
        assertTrue(pipe.cancelled);
        LinkHub.haltIo=false;
    }
    @Test public void cancelDrainUsesTimeout(){
        FakePipe pipe=new FakePipe(4);
        AsixAsyncRx rx=new AsixAsyncRx(pipe);
        LinkHub.haltIo=false;
        assertTrue(rx.prime());
        rx.cancelAndClose();
        assertEquals(200,pipe.lastTimeout);
        assertTrue(pipe.closed);
        assertTrue(rx.cancelComplete);
        assertEquals(4,rx.cancelBefore);
        assertEquals(4,rx.cancelDrained);
    }
    @Test public void cancelWaitsForDelayedCompletions(){
        FakePipe pipe=new FakePipe(2);
        pipe.delayCancel=2;
        AsixAsyncRx rx=new AsixAsyncRx(pipe,2,1);
        LinkHub.haltIo=false;
        assertTrue(rx.prime());
        rx.cancelAndClose();
        assertTrue(rx.cancelComplete);
        assertEquals(2,rx.cancelDrained);
        assertTrue(rx.cancelTimeouts>=2);
        assertTrue(pipe.closed);
    }
    @Test public void staleCompletionIsIgnoredAndDoesNotDropTheQueue(){
        FakePipe pipe=new FakePipe(2);
        pipe.staleOnce=true;
        AsixAsyncRx rx=new AsixAsyncRx(pipe,2,1);
        LinkHub.haltIo=false;
        AsixAsyncRx.Packet packet=rx.take(40);
        assertEquals(4,packet.bytes);
        assertEquals(1,rx.stale);
        assertEquals(2,rx.active());
        rx.cancelAndClose();
    }
    @Test public void allowedDepthsAreAccepted(){
        for(int slots:AsixRxDepth.ALLOWED){
            FakePipe pipe=new FakePipe(slots);
            AsixAsyncRx rx=new AsixAsyncRx(pipe,slots,1);
            LinkHub.haltIo=false;
            assertTrue(rx.prime());
            assertEquals(slots,rx.active());
            assertEquals(slots,rx.slots());
            rx.cancelAndClose();
        }
        assertEquals(4,new AsixAsyncRx(new FakePipe(4),3,1).slots());
    }
    static final class FakePipe implements AsixAsyncRx.Pipe {
        boolean failQueue,timeout,cancelled,closed,staleOnce;
        int lastTimeout=-1,next,delayCancel,cancelNext;
        final int slots;
        final byte[][] data;
        FakePipe(int slots){this.slots=slots;this.data=new byte[slots][8];}
        public boolean queue(int slot){
            if(failQueue || closed)return false;
            data[slot][0]=1;data[slot][1]=2;data[slot][2]=3;data[slot][3]=4;
            return true;
        }
        public int waitDone(int timeoutMs){
            lastTimeout=timeoutMs;
            if(closed)return AsixAsyncRx.TIMEOUT;
            if(cancelled){
                if(delayCancel>0){delayCancel--;return AsixAsyncRx.TIMEOUT;}
                return cancelNext<slots?cancelNext++:AsixAsyncRx.TIMEOUT;
            }
            if(timeout){
                if(timeoutMs>0)try{Thread.sleep(timeoutMs);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                return AsixAsyncRx.TIMEOUT;
            }
            if(staleOnce){staleOnce=false;return AsixAsyncRx.STALE;}
            return next++%slots;
        }
        public int received(int slot){return 4;}
        public byte[] data(int slot){return data[slot];}
        public void cancelAll(){cancelled=true;}
        public void closeAll(){closed=true;}
    }
}
