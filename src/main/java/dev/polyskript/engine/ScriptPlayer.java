package dev.polyskript.engine;

import net.minecraft.server.level.ServerPlayer;
import org.graalvm.polyglot.HostAccess;

import java.util.UUID;

/** A deliberately small player facade exposed to scripts instead of Minecraft objects. */
public final class ScriptPlayer {
    private final ScriptManager manager;
    private final UUID id;
    private final String name;
    private final boolean operator;

    ScriptPlayer(ScriptManager manager, ServerPlayer player) {
        this.manager = manager;
        this.id = player.getUUID();
        this.name = player.getName().getString();
        this.operator = manager.isPlayerOperator(player);
    }

    @HostAccess.Export
    public String getName() {
        return name;
    }

    @HostAccess.Export
    public boolean isOperator() {
        return operator;
    }

    @HostAccess.Export
    public boolean sendMessage(String message) {
        return manager.sendPlayerMessage(id, message);
    }

    @HostAccess.Export
    public boolean giveItem(String itemId, int count) {
        return manager.giveItem(id, itemId, count);
    }
}
