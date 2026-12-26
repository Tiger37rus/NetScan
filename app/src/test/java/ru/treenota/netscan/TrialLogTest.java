package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.File;

public class TrialLogTest {
    @Test public void keepsEarlyEvents() throws Exception {
        File file=File.createTempFile("netscan-trial",".log");
        file.deleteOnExit();
        TrialLog log=new TrialLog(file);
        log.add("USB detach");
        log.add("PPPoE этап");
        log.add("аварийное отключение");
        Thread.sleep(200);
        TrialLog restored=new TrialLog(file);
        restored.load();
        assertTrue(log.full().contains("USB detach"));
        assertTrue(restored.full().contains("PPPoE этап"));
        assertTrue(restored.full().contains("аварийное отключение"));
        assertFalse(restored.full().contains("пароль"));
    }
}
