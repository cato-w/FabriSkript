package dev.polyskript.engine;

import org.graalvm.polyglot.HostAccess;

/** A tiny event facade; it exposes cancellation only, never the Minecraft event object. */
public final class ScriptEvent {
    private boolean cancelled;

    @HostAccess.Export
    public void cancel() {
        cancelled = true;
    }

    @HostAccess.Export
    public void uncancel() {
        cancelled = false;
    }

    @HostAccess.Export
    public boolean isCancelled() {
        return cancelled;
    }
}
