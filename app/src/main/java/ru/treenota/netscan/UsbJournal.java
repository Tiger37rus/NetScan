package ru.treenota.netscan;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class UsbJournal {
    static final int LIMIT = 32000;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private static final String OMITTED = "Ранние записи сокращены…\n";
    private final String header;
    private String entries;

    UsbJournal(String version, int build, String model, String android, int api, String saved) {
        header = "NetScan " + version + " · build " + build + "\n"
                + model + " · Android " + android + " (API " + api + ")\n";
        entries = saved == null ? "" : bounded(saved);
    }

    void add(String line) {
        entries = bounded(entries + LocalTime.now().format(CLOCK) + "  " + line + "\n");
    }
    void addPrepared(String block){
        if(block==null || block.isEmpty())return;
        entries=bounded(entries+(block.endsWith("\n")?block:block+"\n"));
    }

    private String bounded(String value) {
        int room = LIMIT - header.length();
        if (value.length() <= room) return value;
        int start = value.length() - room + OMITTED.length();
        int end = value.indexOf('\n', start);
        if (end >= 0 && end < value.length()-1) start = end + 1;
        if (Character.isLowSurrogate(value.charAt(start))) start++;
        return OMITTED + value.substring(start);
    }

    String snapshot() { return entries; }
    String report() { return header + entries; }
    void clear() { entries = ""; }
}
