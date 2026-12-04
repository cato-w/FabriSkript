package dev.polyskript.gui;

import dev.polyskript.engine.ScriptManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.SimpleContainer;

/** Read-only display slots: menu clicks are reported to scripts and never move items. */
public final class ScriptGuiMenu extends ChestMenu {
    private final ScriptGui gui;
    private final ScriptManager scripts;
    private final ServerPlayer viewer;
    private boolean closed;

    public static void open(ServerPlayer player, ScriptGui gui, ScriptManager scripts) {
        SimpleContainer container = new SimpleContainer(gui.rows() * 9);
        for (ScriptGui.Item item : gui.items()) {
            Identifier key = Identifier.parse(item.itemId());
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(key), item.count());
            if (stack.isEmpty()) continue;
            if (!item.name().isBlank()) stack.set(DataComponents.CUSTOM_NAME, Component.literal(item.name()));
            container.setItem(item.slot(), stack);
        }
        player.openMenu(new SimpleMenuProvider(
                (syncId, inventory, ignored) -> new ScriptGuiMenu(gui, scripts, player, syncId, inventory, container),
                Component.literal(gui.title())));
    }

    private ScriptGuiMenu(ScriptGui gui, ScriptManager scripts, ServerPlayer viewer,
                         int syncId, Inventory inventory, SimpleContainer container) {
        super(menuType(gui.rows()), syncId, inventory, container, gui.rows());
        this.gui = gui;
        this.scripts = scripts;
        this.viewer = viewer;
    }

    private static MenuType<?> menuType(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput clickType, Player player) {
        if (slotId >= 0 && slotId < gui.rows() * 9) {
            scripts.guiClicked(gui, viewer, slotId, button, clickType.name());
            return;
        }
        // Shift-click could move a player's items into the display inventory.
        if (clickType == ContainerInput.QUICK_MOVE) return;
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return slot.index >= gui.rows() * 9 && super.canDragTo(slot);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index >= gui.rows() * 9 && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!closed) {
            closed = true;
            scripts.guiClosed(gui, viewer);
        }
    }
}

