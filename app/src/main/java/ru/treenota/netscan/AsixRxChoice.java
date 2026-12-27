package ru.treenota.netscan;

/** Compact receive-mode cycle: sync, UsbRequest depths, optional recovery. */
final class AsixRxChoice {
    boolean async;
    int depth=AsixRxDepth.DEFAULT;
    boolean recover;
    void tap(){
        if(!async){
            async=true;
            depth=AsixRxDepth.DEFAULT;
            recover=false;
            return;
        }
        if(!recover && depth==AsixRxDepth.DEFAULT){depth=1;return;}
        if(!recover && depth==1){depth=2;return;}
        if(!recover && depth==2){depth=8;return;}
        if(!recover && depth==8){recover=true;depth=AsixRxDepth.DEFAULT;return;}
        if(recover && depth==AsixRxDepth.DEFAULT){depth=1;return;}
        if(recover && depth==1){depth=2;return;}
        if(recover && depth==2){depth=8;return;}
        async=false;
        depth=AsixRxDepth.DEFAULT;
        recover=false;
    }
    String label(){
        if(!async)return "Приём · Синхронный (BulkTransfer)";
        return "Приём · UsbRequest · очередь "+AsixRxDepth.clamp(depth)
            +" · восстановление "+(recover?"вкл":"выкл");
    }
}
