package ru.treenota.netscan;

/** Shared emergency stop. Safe to call more than once. Does not wait for USB. */
final class Halt {
    private volatile boolean started;
    private volatile String reason="";
    private volatile long startedAt;
    synchronized boolean begin(String why){
        if(started)return false;
        started=true;
        reason=why==null?"":why;
        startedAt=System.nanoTime();
        return true;
    }
    boolean started(){return started;}
    String reason(){return reason;}
    long elapsedMs(){
        if(!started)return 0;
        long ms=(System.nanoTime()-startedAt)/1000000L;
        return ms<0?0:ms;
    }
    synchronized void reset(){started=false;reason="";startedAt=0;}
}
