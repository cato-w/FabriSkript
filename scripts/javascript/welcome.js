// Example: this runs when the server starts.
console.log("PolySkript JS is ready.");

events.onPlayerJoin((player) => {
  vars.set("last_js_joined", player.getName());
  player.sendMessage(`Welcome to the server, ${player.getName()}!`);
});

events.onPlayerChat((player, message, event) => {
  if (message.toLowerCase().includes("spoiler")) {
    event.cancel();
    player.sendMessage("That message was hidden by the script.");
  }
});

events.onPlayerDeath((player) => {
  server.broadcast(`${player.getName()} died.`);
});

events.onPlayerRespawn((player) => {
  player.sendMessage("You made it back!");
});

events.onBlockBreak((player, blockId, event) => {
  if (blockId === "minecraft:diamond_ore") {
    event.cancel();
    player.sendMessage("That ore is protected by this script.");
  }
});

commands.register("jshello", (player, args) => {
  const suffix = args.length ? ` You said: ${args}` : "";
  player.sendMessage(`Hello, ${player.getName()}!${suffix}`);
});

// Players can open this after startup with /psgui welcome.
gui.register(
  "welcome",
  "Welcome menu",
  3,
  [
    { slot: 11, item: "minecraft:emerald", count: 1, name: "A shiny hello" },
    { slot: 15, item: "minecraft:book", count: 1, name: "About this server" }
  ],
  (playerName, slot, button, action) => {
    console.log(`${playerName} clicked slot ${slot}; action=${action}; button=${button}`);
  },
  (playerName) => console.log(`${playerName} closed the menu`)
);
