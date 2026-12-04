package dev.polyskript.engine;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.polyskript.PolySkript;
import dev.polyskript.config.PolySkriptConfig;
import dev.polyskript.gui.ScriptGui;
import dev.polyskript.gui.ScriptGuiApi;
import dev.polyskript.gui.ScriptGuiMenu;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Source;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.lang.reflect.Type;
import java.util.concurrent.ConcurrentHashMap;

public final class ScriptManager implements AutoCloseable {
    private static final int MAX_EVENT_LISTENERS = 256;
    private static final int MAX_SCRIPT_COMMANDS = 128;
    private static final int MAX_MESSAGE_LENGTH = 256;
    private static final int MAX_VARIABLES = 2048;
    private static final int MAX_VARIABLE_LENGTH = 256;
    private static final int MAX_LIST_ITEMS = 1000;
    private static final int MAX_LIST_STORAGE_LENGTH = 32_768;
    private static final int MAX_VARIABLE_FILE_LENGTH = 4_194_304;
    private static final String LIST_PREFIX = "@list:";
    private static final Gson GSON = new Gson();
    private static final Type VARIABLE_MAP_TYPE = new TypeToken<Map<String, String>>() { }.getType();

    private final Path scriptsRoot;
    private final PolySkriptConfig config;
    private final Engine engine;
    private final List<Context> contexts = new ArrayList<>();
    private final Map<String, ScriptGui> guis = new ConcurrentHashMap<>();
    private final List<PlayerEventListener> playerEventListeners = new ArrayList<>();
    private final List<PlayerChatListener> playerChatListeners = new ArrayList<>();
    private final List<BlockBreakListener> blockBreakListeners = new ArrayList<>();
    private final Map<String, ScriptCommand> scriptCommands = new ConcurrentHashMap<>();
    private final Map<String, String> variables = new ConcurrentHashMap<>();
    private final Path variablesFile;
    private MinecraftServer server;

    public ScriptManager(Path scriptsRoot, PolySkriptConfig config) {
        this.scriptsRoot = scriptsRoot;
        this.variablesFile = scriptsRoot.resolve("variables.json");
        this.config = config;
        this.engine = createEngine();
    }

    private static Engine createEngine() {
        // GraalJS finds its language through the context class loader, which is not the mod class loader under Fabric.
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(ScriptManager.class.getClassLoader());
        try {
            return Engine.newBuilder("js")
                    .option("engine.WarnInterpreterOnly", "false")
                    .build();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    public void loadAll(MinecraftServer server) {
        this.server = server;
        if (!config.enabled || !config.loadScriptsOnStartup) {
            return;
        }

        try {
            Path javascriptDirectory = scriptsRoot.resolve("javascript");
            Path skriptDirectory = scriptsRoot.resolve("skript");
            Files.createDirectories(javascriptDirectory);
            Files.createDirectories(skriptDirectory);
            loadVariables();
            List<Path> scripts;
            try (var javascript = Files.walk(javascriptDirectory);
                 var skript = Files.walk(skriptDirectory)) {
                scripts = java.util.stream.Stream.concat(javascript, skript)
                        .filter(Files::isRegularFile)
                        .filter(ScriptManager::isSupportedScript)
                        .sorted(Comparator.comparing(path -> scriptsRoot.relativize(path).toString().toLowerCase()))
                        .limit(config.maxScriptCount)
                        .toList();
            }

            for (Path script : scripts) {
                load(script, server);
            }
        } catch (IOException exception) {
            PolySkript.LOGGER.error("Could not read scripts directory: {}", scriptsRoot, exception);
        }
    }

    private static boolean isSupportedScript(Path path) {
        String fileName = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        return fileName.endsWith(".js") || fileName.endsWith(".sk");
    }

    private void load(Path script, MinecraftServer server) {
        HostAccess scriptHostAccess = HostAccess.newBuilder(HostAccess.NONE)
                .allowAccessAnnotatedBy(HostAccess.Export.class)
                .build();

        Context context = Context.newBuilder("js")
                .engine(engine)
                .allowHostAccess(scriptHostAccess)
                .allowHostClassLookup(className -> false)
                .allowIO(false)
                .allowNativeAccess(false)
                .allowCreateThread(false)
                .allowExperimentalOptions(false)
                .build();

        try {
            String scriptName = script.getFileName().toString();
            context.getBindings("js").putMember("console", new ScriptConsole(scriptName));
            if (config.allowMinecraftApi) {
                context.getBindings("js").putMember("gui", new ScriptGuiApi(this, context));
                context.getBindings("js").putMember("events", new ScriptEventsApi(this, context, scriptName));
                context.getBindings("js").putMember("commands", new ScriptCommandsApi(this, context, scriptName));
                context.getBindings("js").putMember("server", new ScriptServerApi(this));
                context.getBindings("js").putMember("vars", new ScriptVariablesApi(this));
            }
            String code = Files.readString(script);
            if (scriptName.endsWith(".sk")) {
                if (!config.allowMinecraftApi) {
                    throw new IllegalStateException("Skript files require allowMinecraftApi=true.");
                }
                code = SkriptTranslator.translate(code, scriptName);
            }
            Source source = Source.newBuilder("js", code, scriptName).build();
            context.eval(source);
            contexts.add(context);

            if (config.logScriptLoads) {
                PolySkript.LOGGER.info("Loaded script: {}", script.getFileName());
            }
        } catch (Exception exception) {
            removeScriptRegistrations(context);
            context.close();
            if (config.logScriptErrors) {
                PolySkript.LOGGER.error("Script failed: {}", script.getFileName(), exception);
            }
        }
    }

    private void loadVariables() {
        if (!Files.exists(variablesFile)) return;
        try {
            if (Files.size(variablesFile) > MAX_VARIABLE_FILE_LENGTH) {
                PolySkript.LOGGER.error("Script variable file is larger than the {} byte limit.", MAX_VARIABLE_FILE_LENGTH);
                return;
            }
            Map<String, String> loaded = GSON.fromJson(Files.readString(variablesFile), VARIABLE_MAP_TYPE);
            if (loaded == null) return;
            loaded.entrySet().stream()
                    .filter(entry -> isValidVariable(entry.getKey(), entry.getValue()))
                    .limit(MAX_VARIABLES)
                    .forEach(entry -> variables.put(entry.getKey(), entry.getValue()));
        } catch (Exception exception) {
            PolySkript.LOGGER.error("Could not read script variables from {}.", variablesFile, exception);
        }
    }

    public String getVariable(String name) {
        if (!isValidVariableName(name)) return "";
        String value = variables.getOrDefault(name, "");
        return value.startsWith(LIST_PREFIX) ? "" : value;
    }

    public boolean isVariableSet(String name) {
        if (!isValidVariableName(name)) return false;
        String value = variables.get(name);
        return value != null && !value.startsWith(LIST_PREFIX);
    }

    public boolean isPlayerOperator(ServerPlayer player) {
        MinecraftServer currentServer = server;
        return currentServer != null && player != null
                && currentServer.getPlayerList().isOp(new NameAndId(player.getUUID(), player.getName().getString()));
    }

    public synchronized boolean setVariable(String name, String value) {
        if (!isValidVariable(name, value) || variables.getOrDefault(name, "").startsWith(LIST_PREFIX)
                || (!variables.containsKey(name) && variables.size() >= MAX_VARIABLES)) return false;
        variables.put(name, value);
        return saveVariables();
    }

    public synchronized boolean deleteVariable(String name) {
        if (!isValidVariableName(name)) return false;
        variables.remove(name);
        return saveVariables();
    }

    public synchronized boolean addNumber(String name, double amount) {
        if (!isValidVariableName(name) || !Double.isFinite(amount) || Math.abs(amount) > 1_000_000_000D
                || (!variables.containsKey(name) && variables.size() >= MAX_VARIABLES)) return false;
        double current = 0;
        String stored = variables.get(name);
        if (stored != null && !stored.isBlank()) {
            try {
                current = Double.parseDouble(stored);
            } catch (NumberFormatException exception) {
                return false;
            }
        }
        double result = current + amount;
        if (!Double.isFinite(result) || Math.abs(result) > 1_000_000_000D) return false;
        variables.put(name, Double.toString(result));
        return saveVariables();
    }

    public int listSize(String name) {
        List<String> values = readList(name);
        return values == null ? 0 : values.size();
    }

    public String listValue(String name, int index) {
        List<String> values = readList(name);
        return values == null || index < 0 || index >= values.size() ? "" : values.get(index);
    }

    public String[] listSnapshot(String name) {
        List<String> values = readList(name);
        return values == null ? new String[0] : values.toArray(String[]::new);
    }

    public boolean listContains(String name, String value) {
        List<String> values = readList(name);
        return values != null && value != null && values.contains(value);
    }

    public synchronized boolean addListValue(String name, String value) {
        if (!isValidListValue(name, value)) return false;
        List<String> values = readList(name);
        if (values == null || values.size() >= MAX_LIST_ITEMS) return false;
        values.add(value);
        return saveList(name, values);
    }

    public synchronized boolean removeListValue(String name, String value) {
        if (!isValidVariableName(name) || value == null) return false;
        List<String> values = readList(name);
        if (values == null || !values.remove(value)) return false;
        return values.isEmpty() ? deleteVariable(name) : saveList(name, values);
    }

    public synchronized boolean deleteList(String name) {
        if (!isValidVariableName(name) || !variables.getOrDefault(name, "").startsWith(LIST_PREFIX)) return false;
        variables.remove(name);
        return saveVariables();
    }

    private boolean isValidListValue(String name, String value) {
        return isValidVariableName(name) && value != null && value.length() <= MAX_VARIABLE_LENGTH
                && value.chars().noneMatch(Character::isISOControl)
                && (variables.containsKey(name) || variables.size() < MAX_VARIABLES);
    }

    private List<String> readList(String name) {
        if (!isValidVariableName(name)) return null;
        String raw = variables.get(name);
        if (raw == null) return new ArrayList<>();
        if (!raw.startsWith(LIST_PREFIX)) return null;
        try {
            List<String> parsed = GSON.fromJson(raw.substring(LIST_PREFIX.length()), new TypeToken<List<String>>() { }.getType());
            if (parsed == null || parsed.size() > MAX_LIST_ITEMS
                    || parsed.stream().anyMatch(value -> value == null || value.length() > MAX_VARIABLE_LENGTH)) return null;
            return new ArrayList<>(parsed);
        } catch (Exception exception) {
            return null;
        }
    }

    private boolean saveList(String name, List<String> values) {
        String serialized = GSON.toJson(values);
        if (serialized.length() > MAX_LIST_STORAGE_LENGTH) return false;
        variables.put(name, LIST_PREFIX + serialized);
        return saveVariables();
    }

    private boolean saveVariables() {
        try {
            Files.createDirectories(scriptsRoot);
            String serialized = GSON.toJson(variables);
            if (serialized.length() > MAX_VARIABLE_FILE_LENGTH) return false;
            Files.writeString(variablesFile, serialized);
            return true;
        } catch (IOException exception) {
            PolySkript.LOGGER.error("Could not save script variables to {}.", variablesFile, exception);
            return false;
        }
    }

    private static boolean isValidVariable(String name, String value) {
        if (!isValidVariableName(name) || value == null) return false;
        if (value.startsWith(LIST_PREFIX)) {
            if (value.length() > MAX_LIST_STORAGE_LENGTH + LIST_PREFIX.length()) return false;
            try {
                List<String> list = GSON.fromJson(value.substring(LIST_PREFIX.length()), new TypeToken<List<String>>() { }.getType());
                return list != null && list.size() <= MAX_LIST_ITEMS
                        && list.stream().allMatch(item -> item != null && item.length() <= MAX_VARIABLE_LENGTH
                        && item.chars().noneMatch(Character::isISOControl));
            } catch (Exception exception) {
                return false;
            }
        }
        return value.length() <= MAX_VARIABLE_LENGTH && value.chars().noneMatch(Character::isISOControl);
    }

    private static boolean isValidVariableName(String name) {
        return name != null && name.matches("[A-Za-z0-9_.-]{1,64}");
    }

    public boolean registerGui(ScriptGui gui) {
        if (server == null || guis.containsKey(gui.id())) return false;
        guis.put(gui.id(), gui);
        PolySkript.LOGGER.info("Script registered GUI '{}'. Players can open it with /psgui {}.", gui.id(), gui.id());
        return true;
    }

    public boolean registerPlayerEvent(Context context, String scriptName, String event, org.graalvm.polyglot.Value callback) {
        if (server == null || context == null || callback == null || !callback.canExecute()
                || (!event.equals("join") && !event.equals("quit") && !event.equals("death") && !event.equals("respawn"))
                || playerEventListeners.size() >= MAX_EVENT_LISTENERS) return false;
        playerEventListeners.add(new PlayerEventListener(context, scriptName, event, callback));
        return true;
    }

    public boolean registerPlayerChat(Context context, String scriptName, org.graalvm.polyglot.Value callback) {
        if (server == null || context == null || callback == null || !callback.canExecute()
                || playerChatListeners.size() >= MAX_EVENT_LISTENERS) return false;
        playerChatListeners.add(new PlayerChatListener(context, scriptName, callback));
        return true;
    }

    public boolean registerBlockBreak(Context context, String scriptName, org.graalvm.polyglot.Value callback) {
        if (server == null || context == null || callback == null || !callback.canExecute()
                || blockBreakListeners.size() >= MAX_EVENT_LISTENERS) return false;
        blockBreakListeners.add(new BlockBreakListener(context, scriptName, callback));
        return true;
    }

    /** Synchronous so cancellation is applied before the server breaks the block. */
    public boolean playerBlockBreak(ServerPlayer player, String blockId) {
        MinecraftServer currentServer = server;
        if (currentServer == null || player == null || blockId == null || blockId.length() > 128
                || !currentServer.isSameThread()) return true;
        for (BlockBreakListener listener : List.copyOf(blockBreakListeners)) {
            ScriptEvent event = new ScriptEvent();
            try {
                listener.context().enter();
                listener.callback().execute(new ScriptPlayer(this, player), blockId, event);
            } catch (Exception exception) {
                if (config.logScriptErrors) {
                    PolySkript.LOGGER.error("Block-break callback failed in script '{}'.", listener.scriptName(), exception);
                }
            } finally {
                try { listener.context().leave(); } catch (IllegalStateException ignored) { }
            }
            if (event.isCancelled()) return false;
        }
        return true;
    }

    /** Invoked synchronously by Fabric's allow-chat event so scripts can cancel before delivery. */
    public boolean playerChat(ServerPlayer player, String message) {
        MinecraftServer currentServer = server;
        if (currentServer == null || player == null || message == null || message.length() > MAX_MESSAGE_LENGTH
                || !currentServer.isSameThread()) return true;
        for (PlayerChatListener listener : List.copyOf(playerChatListeners)) {
            ScriptEvent event = new ScriptEvent();
            try {
                listener.context().enter();
                listener.callback().execute(new ScriptPlayer(this, player), message, event);
            } catch (Exception exception) {
                if (config.logScriptErrors) {
                    PolySkript.LOGGER.error("Chat callback failed in script '{}'.", listener.scriptName(), exception);
                }
            } finally {
                try { listener.context().leave(); } catch (IllegalStateException ignored) { }
            }
            if (event.isCancelled()) return false;
        }
        return true;
    }

    public boolean registerCommand(Context context, String scriptName, String name,
                                   org.graalvm.polyglot.Value callback) {
        if (server == null || context == null || callback == null || !callback.canExecute()
                || !config.allowCommands
                || name == null || !name.matches("[a-z0-9_-]{1,32}")
                || scriptCommands.size() >= MAX_SCRIPT_COMMANDS) return false;

        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        if (dispatcher.getRoot().getChild(name) != null) return false;
        ScriptCommand registered = new ScriptCommand(context, scriptName, name, callback);
        scriptCommands.put(name, registered);
        dispatcher.register(Commands.literal(name)
                .executes(commandContext -> runScriptCommand(registered, commandContext.getSource(), ""))
                .then(Commands.argument("arguments", StringArgumentType.greedyString())
                        .executes(commandContext -> runScriptCommand(registered, commandContext.getSource(),
                                StringArgumentType.getString(commandContext, "arguments")))));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            server.getCommands().sendCommands(player);
        }
        PolySkript.LOGGER.info("Script '{}' registered player command /{}.", scriptName, name);
        return true;
    }

    private int runScriptCommand(ScriptCommand command, CommandSourceStack source, String arguments) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("This script command can only be used by a player."));
            return 0;
        }
        try {
            command.context().enter();
            command.callback().execute(new ScriptPlayer(this, player), arguments);
        } catch (Exception exception) {
            if (config.logScriptErrors) {
                PolySkript.LOGGER.error("Command /{} failed in script '{}'.", command.name(), command.scriptName(), exception);
            }
        } finally {
            try { command.context().leave(); } catch (IllegalStateException ignored) { }
        }
        return 1;
    }

    private void removeScriptRegistrations(Context context) {
        playerEventListeners.removeIf(listener -> listener.context() == context);
        playerChatListeners.removeIf(listener -> listener.context() == context);
        blockBreakListeners.removeIf(listener -> listener.context() == context);
        for (ScriptCommand command : List.copyOf(scriptCommands.values())) {
            if (command.context() == context) {
                scriptCommands.remove(command.name(), command);
                if (server != null) {
                    var dispatcher = server.getCommands().getDispatcher();
                    var node = dispatcher.getRoot().getChild(command.name());
                    if (node != null) dispatcher.getRoot().getChildren().remove(node);
                }
            }
        }
    }

    public boolean sendPlayerMessage(java.util.UUID playerId, String message) {
        if (!isSafeMessage(message) || server == null) return false;
        MinecraftServer currentServer = server;
        currentServer.execute(() -> {
            ServerPlayer player = currentServer.getPlayerList().getPlayer(playerId);
            if (player != null && !player.isRemoved()) player.sendSystemMessage(Component.literal(message));
        });
        return true;
    }

    public boolean giveItem(java.util.UUID playerId, String itemId, int count) {
        if (server == null || playerId == null || itemId == null || count < 1 || count > 64
                || !itemId.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]{1,96}")) return false;
        String qualifiedId = itemId.contains(":") ? itemId : "minecraft:" + itemId;
        Identifier identifier = Identifier.tryParse(qualifiedId);
        if (identifier == null) return false;
        Item item = BuiltInRegistries.ITEM.getValue(identifier);
        if (item == Items.AIR) return false;
        MinecraftServer currentServer = server;
        currentServer.execute(() -> {
            ServerPlayer player = currentServer.getPlayerList().getPlayer(playerId);
            if (player == null || player.isRemoved()) return;
            ItemStack stack = new ItemStack(item, count);
            if (!player.getInventory().add(stack)) {
                player.sendSystemMessage(Component.literal("Your inventory is full; the item was not given."));
            }
            player.inventoryMenu.broadcastChanges();
        });
        return true;
    }

    public boolean broadcast(String message) {
        if (!isSafeMessage(message) || server == null) return false;
        MinecraftServer currentServer = server;
        currentServer.execute(() -> currentServer.getPlayerList().broadcastSystemMessage(Component.literal(message), false));
        return true;
    }

    private static boolean isSafeMessage(String message) {
        return message != null && !message.isBlank() && message.length() <= MAX_MESSAGE_LENGTH
                && message.chars().noneMatch(Character::isISOControl);
    }

    public void playerJoined(ServerPlayer player) {
        dispatchPlayerEvent("join", player);
    }

    public void playerQuit(ServerPlayer player) {
        dispatchPlayerEvent("quit", player);
    }

    public void playerDied(ServerPlayer player) {
        dispatchPlayerEvent("death", player);
    }

    public void playerRespawned(ServerPlayer player) {
        dispatchPlayerEvent("respawn", player);
    }

    private void dispatchPlayerEvent(String event, ServerPlayer player) {
        MinecraftServer currentServer = server;
        if (currentServer == null || player == null) return;
        currentServer.execute(() -> {
            if (server != currentServer || (event.equals("join") && player.isRemoved())) return;
            for (PlayerEventListener listener : List.copyOf(playerEventListeners)) {
                if (!listener.event().equals(event)) continue;
                try {
                    listener.context().enter();
                    listener.callback().execute(new ScriptPlayer(this, player));
                } catch (Exception exception) {
                    if (config.logScriptErrors) {
                        PolySkript.LOGGER.error("Player {} callback failed in script '{}'.", event, listener.scriptName(), exception);
                    }
                } finally {
                    try { listener.context().leave(); } catch (IllegalStateException ignored) { }
                }
            }
        });
    }

    public boolean openGui(ServerPlayer player, String id) {
        ScriptGui gui = guis.get(id);
        if (gui == null) return false;
        server.execute(() -> {
            if (player.isRemoved()) return;
            ScriptGuiMenu.open(player, gui, this);
        });
        return true;
    }

    public void guiClicked(ScriptGui gui, ServerPlayer player, int slot, int button, String action) {
        if (server == null) return;
        server.execute(() -> invokeGui(gui, gui.onClick(), player, slot, button, action));
    }

    public void guiClosed(ScriptGui gui, ServerPlayer player) {
        if (server == null || gui.onClose() == null) return;
        server.execute(() -> invokeGui(gui, gui.onClose(), player, -1, 0, "CLOSE"));
    }

    private void invokeGui(ScriptGui gui, org.graalvm.polyglot.Value callback,
                           ServerPlayer player, int slot, int button, String action) {
        if (player.isRemoved() || callback == null) return;
        try {
            gui.context().enter();
            if (slot < 0) callback.execute(player.getName().getString());
            else callback.execute(player.getName().getString(), slot, button, action);
        } catch (Exception exception) {
            if (config.logScriptErrors) PolySkript.LOGGER.error("GUI callback failed for '{}'.", gui.id(), exception);
        } finally {
            try { gui.context().leave(); } catch (IllegalStateException ignored) { }
        }
    }

    @Override
    public void close() {
        for (Context context : contexts) {
            try {
                context.close();
            } catch (Exception exception) {
                PolySkript.LOGGER.warn("Could not close a script context cleanly.", exception);
            }
        }
        contexts.clear();
        guis.clear();
        playerEventListeners.clear();
        playerChatListeners.clear();
        blockBreakListeners.clear();
        scriptCommands.clear();
        server = null;
        engine.close();
    }

    public record ScriptConsole(String scriptName) {
        @HostAccess.Export
        public void log(Object message) {
            PolySkript.LOGGER.info("[{}] {}", scriptName, String.valueOf(message));
        }

        @HostAccess.Export
        public void warn(Object message) {
            PolySkript.LOGGER.warn("[{}] {}", scriptName, String.valueOf(message));
        }

        @HostAccess.Export
        public void error(Object message) {
            PolySkript.LOGGER.error("[{}] {}", scriptName, String.valueOf(message));
        }
    }

    private record PlayerEventListener(Context context, String scriptName, String event,
                                       org.graalvm.polyglot.Value callback) { }
    private record PlayerChatListener(Context context, String scriptName,
                                      org.graalvm.polyglot.Value callback) { }
    private record BlockBreakListener(Context context, String scriptName,
                                      org.graalvm.polyglot.Value callback) { }
    private record ScriptCommand(Context context, String scriptName, String name,
                                 org.graalvm.polyglot.Value callback) { }

}
