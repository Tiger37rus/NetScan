package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServiceLifeTest {
    @Test public void lateStopDoesNotKillNewerStart(){
        ServiceLife life=new ServiceLife();
        life.started(1);
        life.requestStop();
        life.started(2);
        assertFalse(life.mayStop(1));
        assertTrue(life.mayStop(2));
        assertFalse(life.stopping());
    }
    @Test public void restartWaitsForWorker(){
        ServiceLife life=new ServiceLife();
        life.started(3);
        life.requestRestart();
        assertTrue(life.stopping());
        assertFalse(life.mayStop(3));
        assertTrue(life.takeRestart());
        assertFalse(life.stopping());
    }
}
