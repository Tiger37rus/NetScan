package ru.treenota.netscan;

/** Release the interface first, then close the owned descriptor. */
final class UsbClose {
    static void finish(boolean owned,Runnable release,Runnable close){
        try{
            release.run();
        }finally{
            if(owned)close.run();
        }
    }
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
