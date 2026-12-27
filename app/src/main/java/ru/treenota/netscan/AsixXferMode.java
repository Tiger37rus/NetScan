package ru.treenota.netscan;

/** AX88179B transfer modes. Build 63 sync and async stay available. */
final class AsixXferMode {
    static final int SYNC=0;
    static final int ASYNC63=1;
    static final int FULL=2;
    static final int MIN=3;
    static final int SEQ=4;
    static int clamp(int mode){
        if(mode==ASYNC63 || mode==FULL || mode==MIN || mode==SEQ)return mode;
        return SYNC;
    }
    static boolean usbRx(int mode){return clamp(mode)!=SYNC;}
    static boolean usbTx(int mode){
        mode=clamp(mode);
        return mode==FULL || mode==MIN || mode==SEQ;
    }
    static boolean sequential(int mode){return clamp(mode)==SEQ;}
    static int rxSlots(int mode,int chosen){
        mode=clamp(mode);
        if(mode==MIN || mode==SEQ)return 1;
        if(mode==FULL)return 4;
        return AsixRxDepth.clamp(chosen);
    }
    static String text(int mode){
        mode=clamp(mode);
        if(mode==ASYNC63)return "Асинхронный (UsbRequest)";
        if(mode==FULL)return "Режим 1 · UsbRequest RX/TX · очередь 4";
        if(mode==MIN)return "Режим 2 · UsbRequest RX/TX · очередь 1";
        if(mode==SEQ)return "Режим 3 · последовательный UsbRequest";
        return "Синхронный (BulkTransfer)";
    }
}
