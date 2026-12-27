package ru.treenota.netscan;

/** Compact receive-mode cycle: build 63 modes, then three experimental modes. */
final class AsixRxChoice {
    int mode=AsixXferMode.SYNC;
    boolean async;
    int depth=AsixRxDepth.DEFAULT;
    boolean recover;
    void tap(){
        if(mode==AsixXferMode.SYNC){
            mode=AsixXferMode.ASYNC63;
            async=true;
            depth=AsixRxDepth.DEFAULT;
            recover=false;
            return;
        }
        if(mode==AsixXferMode.ASYNC63){
            if(!recover && depth==AsixRxDepth.DEFAULT){depth=1;return;}
            if(!recover && depth==1){depth=2;return;}
            if(!recover && depth==2){depth=8;return;}
            if(!recover && depth==8){recover=true;depth=AsixRxDepth.DEFAULT;return;}
            if(recover && depth==AsixRxDepth.DEFAULT){depth=1;return;}
            if(recover && depth==1){depth=2;return;}
            if(recover && depth==2){depth=8;return;}
            mode=AsixXferMode.FULL;
            async=true;
            depth=4;
            recover=false;
            return;
        }
        if(mode==AsixXferMode.FULL){mode=AsixXferMode.MIN;depth=1;recover=false;return;}
        if(mode==AsixXferMode.MIN){mode=AsixXferMode.SEQ;depth=1;recover=false;return;}
        mode=AsixXferMode.SYNC;
        async=false;
        depth=AsixRxDepth.DEFAULT;
        recover=false;
    }
    String label(){
        if(mode==AsixXferMode.SYNC)return "Приём · Синхронный (BulkTransfer)";
        if(mode==AsixXferMode.ASYNC63)
            return "Приём · UsbRequest · очередь "+AsixRxDepth.clamp(depth)
                +" · восстановление "+(recover?"вкл":"выкл");
        return "Приём · "+AsixXferMode.text(mode);
    }
}
