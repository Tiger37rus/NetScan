package ru.treenota.netscan;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

final class LinkHub {
    private static LinkState state=LinkState.idle();
    private static final CopyOnWriteArrayList<Consumer<LinkState>> listeners=new CopyOnWriteArrayList<>();
    static PppLogin pendingLogin;
    static String pendingDevice="",pendingService="",pendingProfile="";
    static PppTarget pendingTarget;
    static boolean pendingInternet,allowForce;
    static String lastJournal="";
    static StaticProfile pendingStatic;
    static CableRun.Mode pendingMode=CableRun.Mode.ONLINE;
    static volatile boolean stopRequested;
    static volatile CableRun run;
    static volatile int generation=1;
    static synchronized int nextSession(){return ++generation;}
    static synchronized void note(String line){
        if(line==null || line.isEmpty())return;
        String clock=LinkClock.stamp(java.time.LocalTime.now(),"");
        StringBuilder stamped=new StringBuilder();
        for(String part:line.split("\n",-1)){
            if(part.isEmpty())continue;
            stamped.append(clock).append(part).append('\n');
        }
        lastJournal=(lastJournal==null?"":lastJournal)+stamped;
    }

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
