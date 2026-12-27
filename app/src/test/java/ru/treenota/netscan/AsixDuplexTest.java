package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixDuplexTest {
    @Test public void defaultModeStaysSynchronous(){
        assertEquals(AsixXferMode.SYNC,AsixXferMode.clamp(99));
        assertFalse(AsixXferMode.usbTx(AsixXferMode.SYNC));
        assertFalse(AsixXferMode.usbTx(AsixXferMode.ASYNC63));
        assertTrue(AsixXferMode.usbRx(AsixXferMode.ASYNC63));
        assertEquals(4,AsixXferMode.rxSlots(AsixXferMode.FULL,1));
        assertEquals(1,AsixXferMode.rxSlots(AsixXferMode.MIN,4));
        assertEquals(1,AsixXferMode.rxSlots(AsixXferMode.SEQ,4));
    }
    @Test public void fullModeSeparatesRxAndTxCompletions(){
        FakePipe pipe=new FakePipe(4);
        AsixDuplex duplex=new AsixDuplex(pipe,4,false);
        LinkHub.haltIo=false;
        AsixDuplex.Packet packet=duplex.take(20);
        assertEquals(4,packet.bytes);
        assertEquals(4,duplex.activeRx());
        assertEquals(0,duplex.activeTx());
        pipe.txFirst=true;
        assertEquals(8,duplex.send(new byte[8],50));
        assertEquals(1,duplex.txCompleted);
        assertEquals(0,duplex.activeTx());
        AsixDuplex.Packet held=duplex.take(20);
        assertEquals(4,held.bytes);
        duplex.cancelAndClose();
        assertTrue(duplex.cancelComplete);
        assertTrue(pipe.cancelled);
    }
    @Test public void minModeKeepsOneRxAndOneTx(){
        FakePipe pipe=new FakePipe(1);
        AsixDuplex duplex=new AsixDuplex(pipe,1,false);
        LinkHub.haltIo=false;
        assertEquals(4,duplex.take(20).bytes);
        assertEquals(1,duplex.activeRx());
        assertEquals(8,duplex.send(new byte[8],50));
        assertTrue(pipe.maxTx<=1);
        assertTrue(pipe.maxRx<=1);
        duplex.cancelAndClose();
    }
    @Test public void sequentialModeDoesNotOverlapRxAndTx(){
        FakePipe pipe=new FakePipe(1);
        AsixDuplex duplex=new AsixDuplex(pipe,1,true);
        LinkHub.haltIo=false;
        assertEquals(8,duplex.send(new byte[8],50));
        assertEquals(0,duplex.activeRx());
        assertEquals(0,duplex.activeTx());
        assertEquals(4,duplex.take(20).bytes);
        assertEquals(0,duplex.activeRx());
        assertEquals(8,duplex.send(new byte[8],50));
        assertFalse(pipe.overlap);
        assertEquals(0,pipe.cancelsBeforeClose);
        duplex.cancelAndClose();
        assertEquals(1,pipe.cancels);
    }
    @Test public void sequentialTxWaitsForRxWithoutCancel(){
        FakePipe pipe=new FakePipe(1);
        pipe.holdRx=true;
        AsixDuplex duplex=new AsixDuplex(pipe,1,true);
        LinkHub.haltIo=false;
        AsixDuplex.Packet packet=duplex.take(20);
        assertEquals(AsixDuplex.TIMEOUT,packet.status);
        assertEquals(1,duplex.activeRx());
        pipe.holdRx=false;
        assertEquals(8,duplex.send(new byte[8],80));
        assertEquals(0,pipe.cancels);
        AsixDuplex.Packet held=duplex.take(20);
        assertEquals(4,held.bytes);
        duplex.cancelAndClose();
    }
    @Test public void txTimeoutIsBoundedAndDoesNotHideFailure(){
        FakePipe pipe=new FakePipe(1);
        pipe.holdTx=true;
        AsixDuplex duplex=new AsixDuplex(pipe,1,false);
        LinkHub.haltIo=false;
        long started=System.nanoTime();
        assertEquals(-1,duplex.send(new byte[8],30));
        assertTrue(duplex.firstTxError!=Integer.MIN_VALUE);
        assertTrue((System.nanoTime()-started)<1_000_000_000L);
        duplex.cancelAndClose();
    }
    static final class FakePipe implements AsixDuplex.Pipe {
        final int slots;
        final boolean[] rxQueued;
        final byte[][] data;
        boolean txQueued,cancelled,closed,txFirst,holdRx,holdTx,overlap;
        int txBytes=-1,cancels,cancelsBeforeClose,maxRx,maxTx,rxDone;
        FakePipe(int slots){
            this.slots=slots;
            this.rxQueued=new boolean[slots];
            this.data=new byte[slots][8];
        }
        public boolean queueRx(int slot){
            if(closed || slot<0 || slot>=slots)return false;
            if(txQueued)overlap=true;
            rxQueued[slot]=true;
            data[slot][0]=1;data[slot][1]=2;data[slot][2]=3;data[slot][3]=4;
            maxRx=Math.max(maxRx,activeRx());
            return true;
        }
        public boolean queueTx(byte[] payload){
            if(closed || txQueued)return false;
            if(activeRx()>0)overlap=true;
            txQueued=true;
            txBytes=payload==null?0:payload.length;
            maxTx=Math.max(maxTx,1);
            return true;
        }
        public int waitDone(int timeoutMs){
            if(closed)return AsixDuplex.TIMEOUT;
            if(cancelled){
                if(txQueued){txQueued=false;return AsixDuplex.TX_DONE;}
                for(int i=0;i<slots;i++)if(rxQueued[i]){rxQueued[i]=false;return i;}
                return AsixDuplex.TIMEOUT;
            }
            if(txQueued && (txFirst || !holdTx) && (!holdRx || activeRx()==0)){
                txQueued=false;
                txFirst=false;
                return AsixDuplex.TX_DONE;
            }
            if(!holdRx){
                for(int i=0;i<slots;i++)if(rxQueued[i]){rxQueued[i]=false;rxDone++;return i;}
            }
            if(txQueued && !holdTx){txQueued=false;return AsixDuplex.TX_DONE;}
            if(timeoutMs>0)try{Thread.sleep(timeoutMs);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            return AsixDuplex.TIMEOUT;
        }
        public int received(int slot){return 4;}
        public byte[] data(int slot){return data[slot];}
        public int txBytes(){return txBytes;}
        public void cancelAll(){cancelled=true;cancels++;if(!closed)cancelsBeforeClose=cancels;}
        public void closeAll(){closed=true;}
        int activeRx(){int n=0;for(boolean slot:rxQueued)if(slot)n++;return n;}
    }
}
