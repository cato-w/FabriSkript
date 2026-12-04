package dev.polyskript.engine;

import org.graalvm.polyglot.HostAccess;

/** Safe server-wide operations available to scripts. */
public final class ScriptServerApi {
    private final ScriptManager manager;

    ScriptServerApi(ScriptManager manager) {
        this.manager = manager;
    }

    @HostAccess.Export
    public boolean broadcast(String message) {
        return manager.broadcast(message);
    }
}
