package ru.treenota.netscan;

/** Empty USB reads. Android reports timeout and error with the same negative code. */
final class UsbRead {
    static boolean immediateMiss(int n,long waitedNs){
        return n<=0 && waitedNs>=0 && waitedNs<5_000_000L;
    }
    static boolean lostDevice(boolean listed){return !listed;}
}
