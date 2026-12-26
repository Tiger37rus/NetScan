package ru.treenota.netscan;

/** One foreground link service. A late stop must not kill a newer start. */
final class ServiceLife {
    private int startId;
    private boolean stopping;
    private boolean restart;
    synchronized void started(int id){
        startId=id;
        stopping=false;
    }
    synchronized void requestStop(){stopping=true;}
    synchronized void requestRestart(){restart=true;stopping=true;}
    synchronized boolean stopping(){return stopping;}
    synchronized boolean takeRestart(){
        boolean again=restart;
        restart=false;
        if(again)stopping=false;
        return again;
    }
    synchronized boolean mayStop(int id){return id==startId && !restart;}
    synchronized int startId(){return startId;}
}
