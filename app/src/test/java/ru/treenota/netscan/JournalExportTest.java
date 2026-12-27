package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class JournalExportTest {
    @Test public void includesUnflushedTail(){
        String full=JournalExport.pendingAndStored("начало\n","=== Испытание a\nзавершение\n");
        assertTrue(full.contains("начало"));
        assertTrue(full.contains("завершение"));
        assertTrue(JournalExport.lastTrial(full).startsWith("=== Испытание a"));
    }
    @Test public void headerKeepsFinishReason(){
        String text=JournalExport.header("0.0.50 Alpha",50,"a","22:00:00","22:01:00","Проверка завершена.","RX 1");
        assertTrue(text.contains("build 50"));
        assertTrue(text.contains("Завершение 22:01:00"));
        assertTrue(text.contains("Проверка завершена."));
    }
    @Test public void fullExportKeepsTechnicalTail(){
        String full=JournalExport.pendingAndStored("USB detach\n","кадр 60 Б\nreleaseInterface · 371 мс\n");
        assertTrue(full.contains("USB detach"));
        assertTrue(full.contains("releaseInterface"));
        assertTrue(UiPolicy.journalClearNeedsConfirm());
    }
}
