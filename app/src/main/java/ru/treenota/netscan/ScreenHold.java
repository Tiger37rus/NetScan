package ru.treenota.netscan;

/** Keep the screen on only while the isolated USB watch is running. */
final class ScreenHold {
    static boolean forWatch(CableRun.Mode mode){
        return mode==CableRun.Mode.WATCH;
    }
}
