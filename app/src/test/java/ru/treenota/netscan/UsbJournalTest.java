package ru.treenota.netscan;

public class UsbJournalTest {
    private static UsbJournal create(String saved) {
        return new UsbJournal("0.0.6 Alpha", 6, "Xiaomi 11T", "14", 34, saved);
    }

    @org.junit.Test public void restoreAndClear() {
        UsbJournal log = create(null);
        String header = log.report();
        org.junit.Assert.assertTrue(header.contains("Xiaomi 11T · Android 14 (API 34)"));
        log.add("0B95:1790 · чтение дескрипторов");
        org.junit.Assert.assertTrue(log.snapshot().matches("[0-9]{2}:[0-9]{2}:[0-9]{2}  0B95:1790 .*\\n"));
        UsbJournal restored = create(log.snapshot());
        org.junit.Assert.assertEquals(log.report(), restored.report());
        restored.clear();
        org.junit.Assert.assertEquals(header, restored.report());
        org.junit.Assert.assertEquals("", restored.snapshot());
    }

    @org.junit.Test public void boundedReport() {
        UsbJournal log = create(null);
        String header = log.report();
        for (int i=0; i<1500; i++) log.add("USB проверка " + i);
        org.junit.Assert.assertTrue(log.report().startsWith(header + "Ранние записи"));
        org.junit.Assert.assertTrue(log.report().endsWith("USB проверка 1499\n"));
        org.junit.Assert.assertTrue(log.report().length() <= UsbJournal.LIMIT);
        log.add("🔌".repeat(20000));
        org.junit.Assert.assertTrue(log.report().length() <= UsbJournal.LIMIT);
        org.junit.Assert.assertTrue(java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(log.report()));
    }

    @org.junit.Test public void preparedKeepsEventTime() {
        UsbJournal log = create(null);
        log.addPrepared("18:27:28  USB detach\n");
        org.junit.Assert.assertTrue(log.report().contains("18:27:28  USB detach"));
        org.junit.Assert.assertFalse(log.report().contains("18:28:08"));
    }
}
