package ru.treenota.netscan;

/** Live USB counters for the load test. Implementations must not reset the adapter. */
interface UsbPulse {
    int frames();
    int usbDone();
    int active();
    int queueErrors();
    int timeouts();
    int waitCalls();
    long waitMs();
    int earlyTimeouts();
    long queueDwellMs();
    long lastRxAgoMs();
    int txErrors();
    default int activeTx(){return 0;}
    default int txDone(){return 0;}
    boolean usbPresent();
    boolean recoverEnabled();
    boolean recovering();
    String tryRecover(String reason);
}
