package dev.polyskript.engine;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Value;

/** Safe event registration surface for JavaScript scripts. */
public final class ScriptEventsApi {
    private final ScriptManager manager;
    private final Context context;
    private final String scriptName;

    ScriptEventsApi(ScriptManager manager, Context context, String scriptName) {
        this.manager = manager;
        this.context = context;
        this.scriptName = scriptName;
    }

    @HostAccess.Export
    public boolean onPlayerJoin(Value callback) {
        return manager.registerPlayerEvent(context, scriptName, "join", callback);
    }

    @HostAccess.Export
    public boolean onPlayerQuit(Value callback) {
        return manager.registerPlayerEvent(context, scriptName, "quit", callback);
    }

    @HostAccess.Export
    public boolean onPlayerChat(Value callback) {
        return manager.registerPlayerChat(context, scriptName, callback);
    }

    @HostAccess.Export
    public boolean onPlayerDeath(Value callback) {
        return manager.registerPlayerEvent(context, scriptName, "death", callback);
    }

    @HostAccess.Export
    public boolean onPlayerRespawn(Value callback) {
        return manager.registerPlayerEvent(context, scriptName, "respawn", callback);
    }

    @HostAccess.Export
    public boolean onBlockBreak(Value callback) {
        return manager.registerBlockBreak(context, scriptName, callback);
    }
}
