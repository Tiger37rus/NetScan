package ru.treenota.netscan;

/** USB CDC Ethernet iMACAddress. Used in memory only, never added to the journal. */
final class EcmAddress {
    interface Strings {
        int get(int index, int lang, byte[] buffer);
    }

    private static int index(byte[] raw) {
        boolean ecm = false, control = false;
        int found = 0;
        for (int i = 0; i < raw.length;) {
            int len = raw[i] & 255;
            if (len < 2 || i + len > raw.length) return 0;
            int type = raw[i + 1] & 255;
            if (type == 2) {
                ecm = len >= 9 && raw[i + 5] == 2;
                control = false;
            } else if (type == 4) {
                control = ecm && len >= 9 && raw[i + 2] == 0 && raw[i + 3] == 0
                        && raw[i + 5] == 2 && raw[i + 6] == 6;
            } else if (control && type == 36 && len >= 13 && raw[i + 2] == 15) {
                if (found != 0) return 0;
                found = raw[i + 3] & 255;
            }
            i += len;
        }
        return found;
    }

    static byte[] read(byte[] raw, Strings source) {
        int id = index(raw);
        if (id == 0) return null;
        byte[] buf = new byte[255];
        try {
            int n = source.get(0, 0, buf);
            if (n < 4 || n != (buf[0] & 255) || (n & 1) != 0 || buf[1] != 3) return null;
            int language = (buf[2] & 255) | ((buf[3] & 255) << 8);
            if (language == 0 || source.get(id, language, buf) != 26
                    || buf[0] != 26 || buf[1] != 3) return null;
            byte[] address = new byte[6];
            for (int k = 0; k < 12; k++) {
                int digit = Character.digit((char) (buf[2 + k * 2] & 255), 16);
                if (digit < 0 || buf[3 + k * 2] != 0) return null;
                address[k / 2] = (byte) ((address[k / 2] << 4) | digit);
            }
            return unicast(address) ? address : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static boolean unicast(byte[] address) {
        if (address == null || address.length != 6 || (address[0] & 1) != 0) return false;
        for (byte b : address) if (b != 0) return true;
        return false;
    }
}
