package ru.treenota.netscan;

import java.util.function.Consumer;

/** A single foreground test. USB stays on the worker thread. */
final class CableRun {
    enum Mode { ONLINE, SESSION, AUTH, PPPOE, STATIC, CONNECT, CHECK, RATE, OPERATOR, OFFER, LEASE, GATEWAY, WATCH, IPTV }

    final Mode mode;
    final String service;
    PppLogin login;
    final StaticProfile profile;
    private final Consumer<String> progress;
    private volatile boolean cancelled;
    volatile boolean ready;
    volatile String lastStage="";
    volatile String link="";
    volatile boolean waitLink,recovering;
    PhyWatch.Reader phy;
    PppTarget target;
    String chosenName="";
    java.util.List<PppoeDiscovery.Seen> discovered=java.util.List.of();
    enum Probe { NONE, PEER, EXTERNAL, DNS, HTTPS }
    interface Tunnel {
        boolean ready();
        int read(byte[] packet);
        void write(byte[] packet,int n);
    }
    volatile Tunnel tunnel;
    Runnable onOnline;
    volatile String ipv4="",dns="",peerIp="",mask="",gateway="",server="";
    volatile long leaseSec;
    volatile boolean lan;
    LinkMarks marks;
    volatile int mru=1492;
    volatile boolean keepAcrossPause;
    volatile long deadlineNs;
    volatile long uiStarted;
    volatile int session;
    volatile IptvMembership.Mode igmpMode=IptvMembership.Mode.AUTO;
    volatile IptvChannel iptv;
    volatile boolean iptvContinue;
    volatile boolean iptvLive,iptvWantFilter;
    volatile String iptvReport="";
    IptvAttach iptvAttach;
    volatile IptvScanJob iptvScan;
    IptvScanAttach iptvScanAttach;
    volatile IptvAutoJob iptvAuto;
    IptvAutoAttach iptvAutoAttach;
    volatile SpeedJob speed;
    volatile SpeedPort speedPort;
    SpeedEngine speedEngine;
    java.util.List<IperfCatalog.Server> speedCatalog=java.util.List.of();
    final IptvPipe iptvPipe=new IptvPipe();
    final IptvPlay iptvPlay=new IptvPlay();
    private volatile Probe probe=Probe.NONE;
    void requestPing(){request(Probe.PEER);}
    void request(Probe next){if(ready && !cancelled && next!=null)probe=next;}
    Probe takeProbe(){Probe next=probe;probe=Probe.NONE;return next;}
    boolean takePing(){return takeProbe()==Probe.PEER;}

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
        lastStage=stage;
        if (!cancelled) progress.accept(stage);
    }
}
