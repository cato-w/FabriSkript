package dev.polyskript.gui;

import dev.polyskript.PolySkript;
import dev.polyskript.engine.ScriptManager;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Value;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Small allowlisted bridge. It accepts plain data and callbacks, never Minecraft objects. */
public final class ScriptGuiApi {
    private final ScriptManager manager;
    private final Context context;

    public ScriptGuiApi(ScriptManager manager, Context context) {
        this.manager = manager;
        this.context = context;
    }

    @HostAccess.Export
    public boolean register(String id, String title, int rows, Value items, Value onClick, Value onClose) {
        try {
            if (id == null || !id.matches("[a-zA-Z0-9_-]{1,32}")) return false;
            if (title == null || title.isBlank() || title.length() > 64 || title.chars().anyMatch(Character::isISOControl)) return false;
            if (rows < 1 || rows > 6 || items == null || !items.hasArrayElements() || items.getArraySize() > rows * 9L) return false;
            if (onClick == null || !onClick.canExecute() || (onClose != null && !onClose.isNull() && !onClose.canExecute())) return false;

            List<ScriptGui.Item> safeItems = new ArrayList<>();
            Set<Integer> occupied = new HashSet<>();
            for (long i = 0; i < items.getArraySize(); i++) {
                Value item = items.getArrayElement(i);
                if (item == null || !item.hasMembers()) return false;
                Value slotValue = item.getMember("slot");
                Value idValue = item.getMember("item");
                Value countValue = item.getMember("count");
                Value nameValue = item.getMember("name");
                if (slotValue == null || !slotValue.fitsInInt() || idValue == null || !idValue.isString()) return false;
                int slot = slotValue.asInt();
                String itemId = idValue.asString().toLowerCase(Locale.ROOT);
                int count = countValue == null || countValue.isNull() ? 1 : (countValue.fitsInInt() ? countValue.asInt() : -1);
                String name = nameValue == null || nameValue.isNull() ? "" : (nameValue.isString() ? nameValue.asString() : null);
                if (slot < 0 || slot >= rows * 9 || !occupied.add(slot)) return false;
                if (!itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || itemId.length() > 128) return false;
                if (count < 1 || count > 64 || name == null || name.length() > 64 || name.chars().anyMatch(Character::isISOControl)) return false;
                safeItems.add(new ScriptGui.Item(slot, itemId, count, name));
            }

            Value close = onClose == null || onClose.isNull() ? null : onClose;
            return manager.registerGui(new ScriptGui(id, title, rows, List.copyOf(safeItems), context, onClick, close));
        } catch (RuntimeException exception) {
            PolySkript.LOGGER.warn("A script supplied an invalid GUI definition.", exception);
            return false;
        }
    }
}
