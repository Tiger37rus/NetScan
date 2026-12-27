package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixRxQueueTest {
    @Test public void recoverRebuildsQueueAndIgnoresOldPipe(){
        Factory factory=new Factory();
        AsixRxQueue queue=new AsixRxQueue(factory,4);
        LinkHub.haltIo=false;
        AsixAsyncRx first=queue.rx();
        assertTrue(first.prime());
        assertEquals(4,first.active());
        AsixRxQueue.Result result=queue.recover("проверка",true,10_000);
        assertTrue(result.ok);
        assertEquals(4,result.beforeActive);
        assertEquals(4,result.afterActive);
        assertTrue(factory.opened.get(0).closed);
        AsixAsyncRx second=queue.rx();
        assertNotSame(first,second);
        assertEquals(2,second.generation());
        assertEquals(AsixAsyncRx.HALT,first.take(20).status);
        AsixAsyncRx.Packet packet=second.take(20);
        assertEquals(4,packet.bytes);
        queue.close();
    }
    @Test public void recoverHonoursLimitPresenceAndSingleFlight(){
        Factory factory=new Factory();
        AsixRxQueue queue=new AsixRxQueue(factory,2);
        queue.rx().prime();
        assertTrue(queue.recover("нет устройства",false,1).skipped);
        AsixRxQueue.Result first=queue.recover("первая",true,10_000);
        assertTrue(first.ok);
        assertTrue(queue.recover("слишком рано",true,11_000).skipped);
        assertTrue(queue.recover("вторая",true,20_000).ok);
        assertTrue(queue.recover("третья",true,30_000).ok);
        assertTrue(queue.recover("четвёртая",true,40_000).skipped);
        assertEquals(3,queue.attempts());
        queue.close();
        assertTrue(queue.recover("после закрытия",true,50_000).skipped);
    }
    @Test public void confirmedStopNeedsMoreThanOneTimeout(){
        assertFalse(AsixRxRecover.confirmedStop(true,true,true,true,false,1,100,100));
        assertFalse(AsixRxRecover.confirmedStop(true,true,true,false,false,8,5000,5000));
        assertFalse(AsixRxRecover.confirmedStop(true,false,true,true,false,8,5000,5000));
        assertTrue(AsixRxRecover.confirmedStop(true,true,true,true,false,8,5000,5000));
        assertFalse(AsixRxRecover.timeoutIsUsbFailure());
    }
    @Test public void receiveChoiceCyclesDepthAndKeepsRecoveryOffByDefault(){
        AsixRxChoice choice=new AsixRxChoice();
        assertFalse(choice.async);
        assertFalse(choice.recover);
        assertEquals(4,choice.depth);
        choice.tap();
        assertTrue(choice.async);
        assertEquals(4,choice.depth);
        assertFalse(choice.recover);
        choice.tap();assertEquals(1,choice.depth);
        choice.tap();assertEquals(2,choice.depth);
        choice.tap();assertEquals(8,choice.depth);
        choice.tap();
        assertTrue(choice.recover);
        assertEquals(4,choice.depth);
        choice.tap();assertEquals(1,choice.depth);
        choice.tap();assertEquals(2,choice.depth);
        choice.tap();assertEquals(8,choice.depth);
        choice.tap();
        assertEquals(AsixXferMode.FULL,choice.mode);
        assertTrue(choice.label().contains("Режим 1"));
        choice.tap();
        assertEquals(AsixXferMode.MIN,choice.mode);
        choice.tap();
        assertEquals(AsixXferMode.SEQ,choice.mode);
        choice.tap();
        assertEquals(AsixXferMode.SYNC,choice.mode);
        assertFalse(choice.async);
        assertFalse(choice.recover);
        assertEquals(4,choice.depth);
    }
    static final class Factory implements AsixRxQueue.Factory {
        final java.util.List<AsixAsyncRxTest.FakePipe> opened=new java.util.ArrayList<>();
        public AsixAsyncRx.Pipe open(int slots){
            AsixAsyncRxTest.FakePipe pipe=new AsixAsyncRxTest.FakePipe(slots);
            opened.add(pipe);
            return pipe;
        }
    }
}
