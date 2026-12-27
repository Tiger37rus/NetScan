package ru.treenota.netscan;

/** Allowed UsbRequest queue depths for AX88179B. */
final class AsixRxDepth {
    static final int DEFAULT=4;
    static final int[] ALLOWED={1,2,4,8};
    static int clamp(int slots){
        for(int allowed:ALLOWED)if(allowed==slots)return slots;
        return DEFAULT;
    }
    static int next(int slots){
        slots=clamp(slots);
        if(slots==1)return 2;
        if(slots==2)return 4;
        if(slots==4)return 8;
        return 1;
    }
}
