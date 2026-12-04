package dev.polyskript.gui;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;

import java.util.List;

/** Immutable, validated description of one script-owned menu. */
public record ScriptGui(String id, String title, int rows, List<Item> items,
                        Context context, Value onClick, Value onClose) {
    public record Item(int slot, String itemId, int count, String name) { }
}
