# PolySkript JS

A server-side scripting mod for Fabric dedicated servers. It runs JavaScript and an initial subset of Skript-style `.sk` scripts through one restricted runtime.

- Minecraft: 26.3
- Java: 25
- Fabric Loader: 0.20.1
- Fabric API: 0.169.0+26.3
- GraalJS: 25.2.4
- Build: Apache Maven

## Build

Install a full JDK 25 and Apache Maven 3.9+ and make sure `java` and `mvn` are on `PATH`. From this folder run:

```bat
build.bat
```

The script gets the official Minecraft 26.3 server jar from Mojang's version manifest, extracts its bundled server classes, then runs `mvn package`. The Fabric API, Loader, and GraalJS dependencies are resolved from their Maven repositories. The first build needs internet access. The output is `target/polyskript-js-0.1.0.jar`; put that jar and Fabric API in a Fabric 26.3 server's `mods` folder.

This project uses Maven directly and does not require Gradle or Fabric Loom. [Fabric Loom](https://wiki.fabricmc.net/documentation:fabric_loom) is a Gradle plugin, so this Maven build uses the official 26.3 server classes as the Minecraft compile dependency and packages the mod without Loom remapping. This relies on 26.3's official unobfuscated server classes and matching Fabric artifacts. If the Minecraft release changes its server jar layout or mappings, update `prepare-minecraft.ps1` and re-check the build.

## Scripts

JavaScript scripts go in `scripts/javascript/`; Skript-style scripts go in `scripts/skript/`. Both folders are created on first launch. Subfolders are scanned too, and scripts load in alphabetical path order when the server finishes starting. File extensions are case-insensitive (`.js`, `.JS`, `.sk`, or `.SK`).

```js
console.log("PolySkript JS is ready.");
```

The JavaScript API currently supports player join, quit, chat, death, respawn, and block-break callbacks, plain-text player messages, broadcasts, script commands, validated item grants, persistent variables, and the GUI API. Chat and block-break callbacks receive an event facade; `event.cancel()` prevents delivery or breaking and `event.uncancel()` clears cancellation. `player.giveItem(itemId, count)` accepts a registered item and a count from 1 to 64. Variables are available as `vars.get(name)`, `vars.set(name, value)`, `vars.isSet(name)`, `vars.delete(name)`, and bounded numeric `vars.addNumber(name, amount)`. Shared list methods include `addListValue`, `removeListValue`, `listContains`, `listSize`, `listValue`, and `deleteList`; names and values are validated.

For example, add a join message with:

```js
events.onPlayerJoin((player) => {
  player.sendMessage(`Welcome, ${player.getName()}!`);
});
```

Register a player-only command with `commands.register("hello", (player, args) => { ... })`. The command is available as `/hello`; `args` contains the text after the command. `server.broadcast(text)` sends a plain-text message to everyone online.

### Skript-style scripts

The `.sk` support currently covers player `on join`, `on quit`, `on chat`, `on death`, `on respawn`, and `on break` events; player commands (`command /name:` with optional `trigger:`); `send`, `broadcast`, `log`, giving registered items to a player, cancellation of chat and block-break events, persistent scalar and list variables, nested `if`/`else` blocks, numeric loops (`loop 5 times:`), and loops over list variables. Conditions support text `is`, `is not`, `contains`, and `does not contain`, list membership, set/unset variables, operator checks (`player is op`), plus numeric equality and greater/less comparisons. Variable effects include `set {name} to text`, bounded `add number to {name}` / `remove number from {name}`, `add text to {list::*}`, `remove text from {list::*}`, and `delete {name}` or `delete {list::*}`. Values are saved in `scripts/variables.json` and shared with JavaScript. Expressions include `player`, `message` (inside `on chat`), `event-block` (inside `on break`), quoted text, numeric literals, `arguments`, numbered command arguments, `loop-value`, `loop-number`, and matching text placeholders such as `%player%`, `%message%`, `%event-block%`, `%arg-2%`, `%loop-value%`, and `%{name}%`.

Item grants must name a registered Minecraft item and use a count from 1 to 64. Loops are capped at 1,000 iterations; each list is capped at 1,000 entries, and the variable file is capped at 4 MiB.

```vb
on quit:
    broadcast "%player% left the server."

command /fruits:
    trigger:
        add "apple" to {fruits::*}
        add "pear" to {fruits::*}
        loop {fruits::*}:
            send "Fruit %loop-number%: %loop-value%" to player

command /hello:
    trigger:
        if arg-1 is "secret":
            send "Hello, %player%! You used the secret word." to player
        else:
            send "Hello, %player%! Try /hello secret." to player
```

This remains a partial implementation of Skript's built-in language. `on death` currently handles player deaths only. Scalar and list variables are stored as text; arithmetic is limited to bounded numeric add/remove effects. Many other events, conditions, expressions, effects, and command options are not implemented. Chat event callbacks run synchronously so cancellation takes effect before delivery. Unsupported `.sk` lines are reported with the file and line number in the server log. Skript add-ons are not supported.

The upstream Skript project is a Paper plugin and depends on Paper APIs. Its plugin runtime cannot be loaded directly by this Fabric mod. PolySkript currently translates a limited set of Skript-style statements into its restricted JavaScript runtime; this is not full Skript compatibility or the upstream Skript runtime. Broader support requires porting the language features onto Fabric's events, commands, and Minecraft types while keeping the script-facing API restricted.

### Player-facing GUI

Register a menu from a script, then players can open it with `/psgui welcome`:

```js
const registered = gui.register(
  "welcome",
  "Welcome menu",
  3,
  [
    { slot: 11, item: "minecraft:emerald", count: 1, name: "A shiny hello" },
    { slot: 15, item: "minecraft:book", count: 1, name: "About this server" }
  ],
  (playerName, slot, button, action) => {
    console.log(`${playerName} clicked menu slot ${slot} (${action}, button ${button})`);
  },
  (playerName) => console.log(`${playerName} closed the menu`)
);

if (!registered) console.warn("The GUI definition was invalid or its id was already used.");
```

Rows must be 1 to 6. Slot indices start at 0 and must be unique and within the menu. Item ids use `namespace:path`; counts are 1 to 64. Titles and item labels are plain text, up to 64 characters. `onClick` receives `(playerName, slot, button, action)`; `onClose` receives `(playerName)`. Clicked menu items stay in the menu. `/psgui` requires `allowCommands`; GUI registration requires `allowMinecraftApi`.

GUI registration returns `false` for malformed definitions or duplicate ids. Ids use letters, digits, `_`, and `-` and are at most 32 characters. The command opens a GUI registered by any loaded script.

## Configuration

On first launch, PolySkript creates `config/polyskript.json`. An example is in `config/polyskript.example.json`.

`allowMinecraftApi` controls whether scripts receive the player, event, broadcast, command, and GUI bridges. `allowCommands` controls `/psgui` and script-defined commands. Other legacy options remain for compatibility; scheduling, script reloads, and execution-time limits are not implemented. In particular, `maxScriptExecutionMillis` is not an enforced timeout. A script with an infinite loop can still stall the server.

## Security notes

Scripts get no Java class lookup, file access, native access, or thread creation. The scripting bridges expose only validated values and callbacks; scripts do not receive Minecraft objects or unrestricted Java access. Player messages and broadcasts are plain text, and callbacks run on the server thread.

The sandbox does not make untrusted scripts safe: scripts run with server-side CPU access and have no enforced execution timeout. Only install scripts you trust.

## License

GPL-3.0-only. See `LICENSE`.
