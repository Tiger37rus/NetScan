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
    boolean usbPresent();
    boolean recoverEnabled();
    boolean recovering();
    String tryRecover(String reason);
}
