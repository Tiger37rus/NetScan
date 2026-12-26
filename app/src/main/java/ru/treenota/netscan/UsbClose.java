package ru.treenota.netscan;

/** Only the owner can release the usbfs claim by closing the descriptor. */
final class UsbClose {
    static void finish(boolean owned,boolean dhcp,boolean stopping,Runnable release,Runnable close){
        // Android releaseInterface also asks the kernel to rebind the driver.
        // On a subsequent claim force may be false because the driver stayed detached.
        try{
            if(!owned || !dhcp || !stopping)release.run();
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
