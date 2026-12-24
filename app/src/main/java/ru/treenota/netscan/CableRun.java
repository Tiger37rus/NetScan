package ru.treenota.netscan;

import java.util.function.Consumer;

/** A single foreground test. Only the cancellation flag crosses threads. */
final class CableRun {
    enum Mode { STATIC, CONNECT, OPERATOR, OFFER, LEASE, GATEWAY }

    final Mode mode;
    final StaticProfile profile;
    private final Consumer<String> progress;
    private volatile boolean cancelled;

    CableRun(Mode mode, Consumer<String> progress) {
        this(mode,progress,null);
    }

    CableRun(Mode mode, Consumer<String> progress, StaticProfile profile) {
        this.profile=profile;
        this.mode = mode;
        this.progress = progress;
    }

    void cancel() { cancelled = true; }
    boolean cancelled() { return cancelled; }
    void stage(String stage) {
        if (!cancelled) progress.accept(stage);
    }
}
