package com.terminaldetector.drmd.gate;

import com.terminaldetector.drmd.inventory.DroneLoadout;
import com.terminaldetector.drmd.inventory.DroneSlot;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;

/** The native gate uses the real zero-id player menu on both sides, including Creative's N route. */
final class UnifiedInventoryProbe {
    static final int BANK = PlayerScreenHandler.OFFHAND_ID + 1;
    static final int HOTBAR = PlayerScreenHandler.HOTBAR_START;

    private UnifiedInventoryProbe() {}

    private static boolean equipped(PlayerScreenHandler menu) {
        if (menu.syncId != 0 || menu.slots.size() < BANK + 5) return false;
        for (int i = 0; i < 5; i++) {
            var slot = menu.getSlot(BANK + i);
            if (!(slot instanceof DroneSlot) || slot.id != BANK + i || slot.getIndex() != i) return false;
        }
        return true;
    }

    static boolean visible(MinecraftClient client) {
        var player = client.player;
        return player != null && client.currentScreen instanceof InventoryScreen menu
                && player.currentScreenHandler == player.playerScreenHandler
                && menu.getScreenHandler() == player.playerScreenHandler && equipped(player.playerScreenHandler);
    }

    static boolean open(ServerPlayerEntity player) {
        return player != null && DroneLoadout.menuOpen(player)
                && player.currentScreenHandler == player.playerScreenHandler && equipped(player.playerScreenHandler);
    }
}
