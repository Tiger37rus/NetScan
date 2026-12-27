package ru.treenota.netscan;

/** One releaseInterface per claimed handle. A second call is refused and logged. */
final class UsbReleaseGate {
    private boolean released;
    synchronized boolean begin(){
        if(released)return false;
        released=true;
        return true;
    }
    synchronized boolean released(){return released;}
}
