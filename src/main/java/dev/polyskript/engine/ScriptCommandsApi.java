package dev.polyskript.engine;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Value;

/** Safe registration surface for player-facing script commands. */
public final class ScriptCommandsApi {
    private final ScriptManager manager;
    private final Context context;
    private final String scriptName;

    ScriptCommandsApi(ScriptManager manager, Context context, String scriptName) {
        this.manager = manager;
        this.context = context;
        this.scriptName = scriptName;
    }

    @HostAccess.Export
    public boolean register(String name, Value callback) {
        return manager.registerCommand(context, scriptName, name, callback);
    }
}
