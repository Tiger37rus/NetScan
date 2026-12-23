package ru.treenota.netscan;

import java.util.Locale;

final class Probe {
    static String family(int vid, int pid) {
        if (vid == 0x0b95 && pid == 0x1790) return "ASIX AX88179 (образец B)";
        if (vid == 0x0bda && pid == 0x8153) return "Realtek RTL8153";
        return null;
    }

    static String hex(int value, int digits) {
        return String.format(Locale.ROOT, "%0" + digits + "X", value);
    }

    private static int word(byte[] raw, int i) {
        return (raw[i] & 255) | ((raw[i+1] & 255) << 8);
    }

    static String revision(byte[] raw, int vid, int pid) {
        if (raw == null || raw.length < 18 || raw[0] != 18 || raw[1] != 1
                || word(raw, 8) != vid || word(raw, 10) != pid || raw[17] == 0)
            return null;
        return hex(word(raw, 12), 4);
    }

    interface Port {
        boolean claim();
        boolean release();
    }

    static void check(Port port, StringBuilder log) {
        if (!port.claim()) {
            log.append("claim(0, false) отказ. Причина неизвестна");
            return;
        }
        try {
            log.append("claim OK · release ");
        } finally {
            log.append(port.release() ? "OK" : "FAIL");
        }
    }
}
