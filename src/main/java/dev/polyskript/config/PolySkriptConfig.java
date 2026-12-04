package dev.polyskript.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.polyskript.PolySkript;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class PolySkriptConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean enabled = true;
    public boolean loadScriptsOnStartup = true;
    public boolean logScriptLoads = true;
    public boolean logScriptErrors = true;
    public boolean debugMode = false;

    // Scripts are deliberately sandboxed. These switches do not grant raw Java access.
    public boolean allowMinecraftApi = true;
    public boolean allowScheduling = true;
    public boolean allowCommands = true;

    public int maxScriptExecutionMillis = 1000;
    public int maxScriptCount = 100;
    public int schedulerMinimumIntervalTicks = 1;

    public static PolySkriptConfig load(Path path) {
        try {
            Files.createDirectories(path.getParent());
            if (Files.notExists(path)) {
                PolySkriptConfig defaults = new PolySkriptConfig();
                Files.writeString(path, GSON.toJson(defaults));
                return defaults;
            }

            PolySkriptConfig loaded = GSON.fromJson(Files.readString(path), PolySkriptConfig.class);
            if (loaded == null) {
                throw new IllegalStateException("Configuration file was empty.");
            }
            loaded.maxScriptExecutionMillis = Math.max(50, Math.min(loaded.maxScriptExecutionMillis, 10000));
            loaded.maxScriptCount = Math.max(1, Math.min(loaded.maxScriptCount, 1000));
            loaded.schedulerMinimumIntervalTicks = Math.max(1, loaded.schedulerMinimumIntervalTicks);
            return loaded;
        } catch (IOException | RuntimeException exception) {
            PolySkript.LOGGER.error("Could not load config. Using defaults.", exception);
            return new PolySkriptConfig();
        }
    }
}
