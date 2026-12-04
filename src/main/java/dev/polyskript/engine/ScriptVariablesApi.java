package dev.polyskript.engine;

import org.graalvm.polyglot.HostAccess;

/** Small validated persistent string store exposed to scripts. */
public final class ScriptVariablesApi {
    private final ScriptManager manager;

    ScriptVariablesApi(ScriptManager manager) {
        this.manager = manager;
    }

    @HostAccess.Export
    public String get(String name) {
        return manager.getVariable(name);
    }

    @HostAccess.Export
    public boolean isSet(String name) {
        return manager.isVariableSet(name);
    }

    @HostAccess.Export
    public boolean set(String name, String value) {
        return manager.setVariable(name, value);
    }

    @HostAccess.Export
    public boolean delete(String name) {
        return manager.deleteVariable(name);
    }

    @HostAccess.Export
    public boolean addNumber(String name, double amount) {
        return manager.addNumber(name, amount);
    }

    @HostAccess.Export
    public int listSize(String name) {
        return manager.listSize(name);
    }

    @HostAccess.Export
    public String listValue(String name, int index) {
        return manager.listValue(name, index);
    }

    @HostAccess.Export
    public String[] listSnapshot(String name) {
        return manager.listSnapshot(name);
    }

    @HostAccess.Export
    public boolean listContains(String name, String value) {
        return manager.listContains(name, value);
    }

    @HostAccess.Export
    public boolean addListValue(String name, String value) {
        return manager.addListValue(name, value);
    }

    @HostAccess.Export
    public boolean removeListValue(String name, String value) {
        return manager.removeListValue(name, value);
    }

    @HostAccess.Export
    public boolean deleteList(String name) {
        return manager.deleteList(name);
    }
}
