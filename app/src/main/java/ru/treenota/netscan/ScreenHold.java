package ru.treenota.netscan;

/** Keep the screen on only during special diagnostics. */
final class ScreenHold {
    static boolean forWatch(CableRun.Mode mode){
        return mode==CableRun.Mode.WATCH || mode==CableRun.Mode.CHECK || mode==CableRun.Mode.RATE || mode==CableRun.Mode.IPTV;
    }
}
