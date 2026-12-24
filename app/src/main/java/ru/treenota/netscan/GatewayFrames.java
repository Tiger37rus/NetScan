package ru.treenota.netscan;

import java.util.Arrays;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;
import static ru.treenota.netscan.Dhcp.sum;

/** Ethernet II, untagged IPv4. No sockets, no remote targets, no forwarding. */
final class GatewayFrames {
    private final byte[] client, local, router;
    private byte[] peer;
    private static final byte[] ZERO_IP = new byte[4];

    GatewayFrames(byte[] client, byte[] local, byte[] router) {
        this.client = client.clone();
        this.local = local.clone();
        this.router = router.clone();
    }

    private static int integer(byte[] address) {
        return (word(address, 0) << 16) | word(address, 2);
    }

    private static boolean host(byte[] address, int hosts) {
        int first = address[0] & 255;
        int host = integer(address) & hosts;
        return first > 0 && first != 127 && first < 224 && host != 0 && host != hosts;
    }

    static boolean onLink(byte[] local, byte[] mask, byte[] router) {
        if (mask == null || local == null || router == null ||
                mask.length != 4 || local.length != 4 || router.length != 4) return false;
        int net = integer(mask), hosts = ~net;
        return hosts >= 3 && (hosts & (hosts + 1)) == 0 && !Arrays.equals(local, router)
                && host(local, hosts) && host(router, hosts)
                && (integer(local) & net) == (integer(router) & net);
    }

    private static boolean same(byte[] frame, int start, byte[] expected) {
        for (int i = 0; i < expected.length; i++)
            if (frame[start+i] != expected[i]) return false;
        return true;
    }

    private static void copy(byte[] to, int at, byte[] data) {
        System.arraycopy(data, 0, to, at, data.length);
    }

    private byte[] arp(byte[] from, byte[] to, boolean reply) {
        byte[] b = new byte[60];
        if (reply) {
            copy(b, 0, peer);
            copy(b, 32, peer);
        } else Arrays.fill(b, 0, 6, (byte) 255);
        copy(b, 6, client);
        put(b, 12, 0x0806);
        put(b, 14, 1);
        put(b, 16, 0x0800);
        b[18] = 6;
        b[19] = 4;
        put(b, 20, reply ? 2 : 1);
        copy(b, 22, client);
        copy(b, 28, from);
        copy(b, 38, to);
        return b;
    }

    void resetPeer(){peer=null;}
    byte[] probe() { return arp(ZERO_IP, local, false); }
    byte[] lookup() { return arp(local, router, false); }
    byte[] answer() { return arp(local, router, true); }

    enum Arp { IGNORE, CONFLICT, RESOLVED, REQUEST }

    Arp receiveArp(byte[] b, int n, boolean resolving) {
        if (n < 42 || n > b.length || word(b, 12) != 0x0806 || word(b, 14) != 1
                || word(b, 16) != 0x0800 || b[18] != 6 || b[19] != 4) return Arp.IGNORE;
        int op = word(b, 20);
        if (op != 1 && op != 2) return Arp.IGNORE;
        byte[] source = Arrays.copyOfRange(b, 22, 28);
        if (!EcmAddress.unicast(source) || !same(b, 6, source) || Arrays.equals(client, source))
            return Arp.IGNORE;
        if (same(b, 28, local) || (op == 1 && same(b, 28, ZERO_IP) && same(b, 38, local)))
            return Arp.CONFLICT;
        if (!same(b, 28, router) || !same(b, 38, local)) return Arp.IGNORE;
        if (resolving && op == 2 && same(b, 0, client) && same(b, 32, client) && peer == null) {
            peer = source;
            return Arp.RESOLVED;
        }
        if (op == 1 && Arrays.equals(peer, source)) return Arp.REQUEST;
        return Arp.IGNORE;
    }

    // One hop. The echo data contains a new random challenge for this run.
    byte[] echo(int sequence, byte[] challenge) {
        byte[] b = new byte[42 + challenge.length];
        copy(b, 0, peer);
        copy(b, 6, client);
        put(b, 12, 0x0800);
        b[14] = 0x45;
        put(b, 16, b.length - 14);
        put(b, 18, sequence);
        b[22] = 1;
        b[23] = 1;
        copy(b, 26, local);
        copy(b, 30, router);
        put(b, 24, ~sum(b, 14, 20, 0));
        b[34] = 8;
        put(b, 38, word(challenge, 0));
        put(b, 40, sequence);
        copy(b, 42, challenge);
        put(b, 36, ~sum(b, 34, b.length - 34, 0));
        return b;
    }

    boolean isEchoReply(byte[] b, int n, byte[] request) {
        if (peer == null || n < 42 || n > b.length || !same(b, 0, client) || !same(b, 6, peer)
                || word(b, 12) != 0x0800 || (b[14] & 0xf0) != 0x40 || b[23] != 1
                || (word(b, 20) & 0xbfff) != 0 || !same(b, 26, router) || !same(b, 30, local))
            return false;
        int h = (b[14] & 15) * 4, icmp = 14 + h, end = 14 + word(b, 16);
        if (h < 20 || end > n || end - icmp != request.length - 34
                || sum(b, 14, h, 0) != 0xffff || word(b, icmp) != 0
                || sum(b, icmp, end-icmp, 0) != 0xffff) return false;
        for (int i = 38; i < request.length; i++)
            if (b[icmp + i - 34] != request[i]) return false;
        return true;
    }
}
