package ru.treenota.netscan;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

final class LinkHub {
    private static LinkState state=LinkState.idle();
    private static final CopyOnWriteArrayList<Consumer<LinkState>> listeners=new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> journals=new CopyOnWriteArrayList<>();
    static PppLogin pendingLogin;
    static String pendingDevice="",pendingService="",pendingProfile="",pendingRevision="";
    static volatile boolean forceAutonomous,systemEthernet;
    static PppTarget pendingTarget;
    static boolean pendingInternet,allowForce;
    static String lastJournal="";
    static StaticProfile pendingStatic;
    static CableRun.Mode pendingMode=CableRun.Mode.ONLINE;
    static volatile boolean stopRequested;
    static volatile boolean haltIo;
    static volatile boolean stallUsb=true;
    static volatile boolean stopOnTxError;
    static volatile boolean asyncRx;
    static volatile int rxSlots=AsixRxDepth.DEFAULT;
    static volatile boolean rxRecover;
    static volatile int xferMode=AsixXferMode.SYNC;
    static volatile UsbPulse pulse;
    static volatile boolean releasing;
    static volatile long releaseStarted;
    static volatile CableRun run;
    static void beginRelease(){releasing=true;releaseStarted=System.nanoTime();note("Освобождение USB");}
    static void endRelease(){releasing=false;releaseStarted=0;}
    static String releaseText(long nowNs){
        if(!releasing)return "";
        long sec=releaseStarted<=0 || nowNs<releaseStarted?0:(nowNs-releaseStarted)/1_000_000_000L;
        return "Освобождение USB · "+sec+" с";
    }
    static volatile int generation=1;
    static synchronized int nextSession(){return ++generation;}
    static synchronized void note(String line){
        if(line==null || line.isEmpty())return;
        long mono=System.nanoTime()/1000000L;
        StringBuilder stamped=new StringBuilder();
        for(String part:line.split("\n",-1)){
            if(part.isEmpty())continue;
            stamped.append(LinkClock.event(java.time.LocalTime.now(),mono,generation,part)).append('\n');
        }
        lastJournal=(lastJournal==null?"":lastJournal)+stamped;
        for(Runnable journal:journals)journal.run();
    }
    static void listenJournal(Runnable listener){if(listener!=null)journals.add(listener);}
    static void forgetJournal(Runnable listener){journals.remove(listener);}

    static synchronized LinkState snapshot(){return state;}
    static void listen(Consumer<LinkState> listener){listeners.add(listener);}
    static void forget(Consumer<LinkState> listener){listeners.remove(listener);}
    static synchronized void set(LinkState next){
        state=next==null?LinkState.idle():next;
        for(Consumer<LinkState> listener:listeners)listener.accept(state);
    }
    static synchronized void clearSecrets(){
        if(pendingLogin!=null){pendingLogin.clear();pendingLogin=null;}
        pendingInternet=false;
    }
    static boolean keepsActivity(){
        LinkState s=snapshot();
        return s.active();
    }
}
