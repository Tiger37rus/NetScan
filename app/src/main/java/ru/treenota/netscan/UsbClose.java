package ru.treenota.netscan;

/** USB close policy restored from the build that disconnected in under a second. */
final class UsbClose {
    static boolean probeBeforeRelease(boolean stopRequested,boolean haltIo){
        return !stopRequested && !haltIo;
    }
    static boolean restoreRegisters(boolean stopRequested,boolean haltIo,boolean phyGone){
        return probeBeforeRelease(stopRequested,haltIo) && !phyGone;
    }
    static boolean usbGoneMessage(boolean stopRequested,boolean haltIo,boolean phyGone){
        return phyGone && !stopRequested && !haltIo;
    }
}
