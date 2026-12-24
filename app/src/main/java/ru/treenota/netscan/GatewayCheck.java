package ru.treenota.netscan;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.function.LongSupplier;

/** Bound to the two endpoints of a single, already-claimed ECM interface. */
final class GatewayCheck {
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final LongSupplier clock;
    private final GatewayFrames frames;
    private final SecureRandom random = new SecureRandom();
    private String error;
    private long received;
    private int answers,fastErrors;

    GatewayCheck(EcmTrial.Input input, LanMarker.Output output, CableRun run,
                 GatewayFrames frames, LongSupplier clock) {
        this.input = input;
        this.output = output;
        this.run = run;
        this.frames = frames;
        this.clock = clock;
    }

    private boolean stopped() {
        if (run.cancelled()) error = "Проверка остановлена.";
        return error != null;
    }

    private boolean send(byte[] packet) {
        if (stopped()) return false;
        if (output.send(packet) == packet.length) return true;
        error = "Не удалось передать кадр по USB.";
        return false;
    }

    enum Phase { PROBE, LOOKUP, PING, IDLE }

    private boolean waitFor(byte[] buffer, Phase phase, byte[] echo, long start, int ms) {

        for (int count=0; count<4096 && !stopped(); count++) {
            long before = clock.getAsLong();
            long left = ms * 1_000_000L - (before - start);
            if (left <= 0) return false;
            int timeout = (int) Math.min(250, (left + 999999) / 1000000);
            int n = input.read(buffer, timeout);
            received = clock.getAsLong();
            if (stopped()) return false;
            if (n <= 0 && received - before < timeout * 500000L) fastErrors++;
            else fastErrors = 0;
            if (n > buffer.length || fastErrors >= 4) {
                error = "Чтение USB прервалось. Проверьте адаптер.";
                return false;
            }
            if (n <= 0) continue;
            GatewayFrames.Arp arp = frames.receiveArp(buffer, n, phase != Phase.PROBE);
            if (arp == GatewayFrames.Arp.CONFLICT) {
                error = "Возможен конфликт IP. Проверка шлюза остановлена.";
                return false;
            }
            if (phase == Phase.LOOKUP && arp == GatewayFrames.Arp.RESOLVED) return true;
            if (phase==Phase.IDLE && arp==GatewayFrames.Arp.REQUEST && answers++<3){
                if(!send(frames.answer()))return false;
            }
            if (phase == Phase.PING) {
                if (arp == GatewayFrames.Arp.REQUEST && answers < 3) {
                    answers++;
                    if (!send(frames.answer())) return false;
                }
                if (received - start <= ms * 1_000_000L && frames.isEchoReply(buffer,n,echo))
                    return true;
            }
        }
        if (!stopped()) error = "Слишком много фоновых кадров. Повторите проверку.";
        return false;
    }

    String test(byte[] buffer) {
        if (stopped()) return error;
        run.stage("Проверяем, свободен ли адрес");
        // RFC 5227 probing window. Probe only the selected local address.
        waitFor(buffer, Phase.PROBE, null, clock.getAsLong(), random.nextInt(1001));
        for (int i=0; i<3; i++) {
            if (!send(frames.probe())) return error;
            waitFor(buffer, Phase.PROBE, null, clock.getAsLong(), i==2 ? 2000 : 1000 + random.nextInt(1001));
        }
        if (stopped()) return error;
        if(run.mode!=CableRun.Mode.STATIC)return ping(buffer);
        String last="";
        try{
            while(!stopped()){
                run.ready=false;
                frames.resetPeer();
                answers=0;
                String report=ping(buffer);
                if(stopped())return report;
                last=report;
                run.ready=true;
                run.stage("Сеанс NetScan · статический IPv4\n"+last);
                while(!stopped() && !run.takePing()){
                    answers=0;
                    waitFor(buffer,Phase.IDLE,null,clock.getAsLong(),250);
                }
            }
            return (run.cancelled()?"Сеанс завершён.":error)+"\nПоследняя проверка\n"+last;
        }finally{run.ready=false;}
    }

    private String ping(byte[] buffer){
        run.stage("Ищем шлюз по ARP");
        boolean resolved = false;
        for (int i=0; i<2 && !resolved; i++) {
            if (!send(frames.lookup())) return error;
            resolved = waitFor(buffer, Phase.LOOKUP, null, clock.getAsLong(), 1100);
        }
        if (stopped()) return error;
        if (!resolved) return "ARP  •  нет ответа шлюза\nPing пропущен.";
        final String connected = "ARP  •  шлюз ответил\n";
        byte[] challenge = new byte[24];
        random.nextBytes(challenge);
        int replies = 0;
        long total = 0;
        for (int sequence=1; sequence<=3; sequence++) {
            run.stage("Ping шлюза  ·  " + sequence + " из 3");
            byte[] request = frames.echo(sequence, challenge);
            long start = clock.getAsLong();
            if (!send(request)) return connected + error;
            if (waitFor(buffer, Phase.PING, request, start, 1000)) {
                total += received - start;
                replies++;
            }
            if (stopped()) return connected + error;
        }
        return connected + "Ping  •  " + replies + " из 3" + (replies == 0
                ? "\nШлюз может ограничивать ICMP."
                : String.format(Locale.ROOT, "  ·  в среднем %.2f мс", total / (replies * 1e6)));
    }
}
