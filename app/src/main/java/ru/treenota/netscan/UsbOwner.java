package ru.treenota.netscan;

/** One holder of the USB data interface. */
final class UsbOwner {
    private static String holder="";
    static synchronized boolean acquire(String who){
        if(who==null || who.isEmpty())return false;
        if(!holder.isEmpty() && !holder.equals(who))return false;
        holder=who;return true;
    }
    static synchronized void release(String who){
        if(who!=null && holder.equals(who))holder="";
    }
    static synchronized boolean heldBy(String who){return holder.equals(who);}
    static synchronized boolean busy(){return !holder.isEmpty();}
    static synchronized String holder(){return holder;}
    static synchronized void reset(){holder="";}
}
