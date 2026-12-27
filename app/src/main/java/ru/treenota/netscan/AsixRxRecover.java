package ru.treenota.netscan;

/** Confirmed receive stop during an active USB load test. A single timeout is not enough. */
final class AsixRxRecover {
    static final int MAX_ATTEMPTS=3;
    static final long SILENCE_MS=3000;
    static final long COOLDOWN_MS=4000;
    static boolean confirmedStop(boolean trialActive,boolean usbPresent,boolean async,boolean recoverOn,
            boolean recovering,int sentSinceLastReply,long lastReplyAgoMs,long lastRxAgoMs){
        if(!trialActive || !usbPresent || !async || !recoverOn || recovering)return false;
        if(sentSinceLastReply<3)return false;
        if(lastReplyAgoMs<SILENCE_MS)return false;
        if(lastRxAgoMs>=0 && lastRxAgoMs<SILENCE_MS)return false;
        return true;
    }
    static boolean timeoutIsUsbFailure(){return false;}
}
