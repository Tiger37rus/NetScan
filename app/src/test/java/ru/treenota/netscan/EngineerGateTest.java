package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class EngineerGateTest {
    @Test public void fiveTapsEnableAndMessagesCountDown(){
        EngineerGate gate=new EngineerGate();
        assertEquals("",gate.tap(1000));
        assertEquals("",gate.tap(1100));
        assertEquals("До включения инженерного меню осталось 2 нажатия",gate.tap(1200));
        assertEquals("До включения инженерного меню осталось 1 нажатие",gate.tap(1300));
        String last=gate.tap(1400);
        assertEquals("Инженерное меню включено",last);
        assertTrue(EngineerGate.enabledAfterTap(last));
    }

    @Test public void pauseResetsSequence(){
        EngineerGate gate=new EngineerGate();
        gate.tap(1000);
        gate.tap(1100);
        gate.tap(1200);
        assertEquals("",gate.tap(5000));
        assertEquals(1,gate.taps());
    }

    @Test public void disableResetsCounter(){
        EngineerGate gate=new EngineerGate();
        gate.tap(1);gate.tap(2);gate.tap(3);
        gate.reset();
        assertEquals(0,gate.taps());
        assertEquals("",gate.tap(10));
    }
}
