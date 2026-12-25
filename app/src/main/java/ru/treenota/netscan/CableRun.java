package ru.treenota.netscan;

import java.util.function.Consumer;

/** A single foreground test. USB stays on the worker thread. */
final class CableRun {
    enum Mode { ONLINE, SESSION, PPPOE, STATIC, CONNECT, OPERATOR, OFFER, LEASE, GATEWAY }

    final Mode mode;
    final String service;
    PppLogin login;
    final StaticProfile profile;
    private final Consumer<String> progress;
    private volatile boolean cancelled;
    private final java.util.concurrent.atomic.AtomicBoolean ping=new java.util.concurrent.atomic.AtomicBoolean();
    volatile boolean ready;
    volatile String lastStage="";
    volatile String link="";
    void requestPing(){if(ready && !cancelled)ping.set(true);}
    boolean takePing(){return ping.getAndSet(false);}

    CableRun(Mode mode, Consumer<String> progress) {
        this(mode,progress,null);
    }

    CableRun(Mode mode, Consumer<String> progress, StaticProfile profile) {
        this(mode,progress,profile,"");
    }
    CableRun(Mode mode, Consumer<String> progress, StaticProfile profile,String service) {
        this.service=service;
        this.profile=profile;
        this.mode = mode;
        this.progress = progress;
    }

    void cancel() { cancelled = true; }
    boolean cancelled() { return cancelled; }
    void stage(String stage) {
        if (!cancelled) {lastStage=stage;progress.accept(stage);}
    }
}
