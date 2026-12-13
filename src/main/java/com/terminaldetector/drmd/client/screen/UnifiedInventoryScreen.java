package com.terminaldetector.drmd.client.screen;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.player.PlayerEntity;

/** Explicit entry from N and from the catalogue. E keeps vanilla screen selection. */
public final class UnifiedInventoryScreen extends InventoryScreen {
    private UnifiedInventoryScreen(PlayerEntity owner) { super(owner); }
    public static void open() {
        var client=MinecraftClient.getInstance();
        var player=client.player;
        if(player==null || player.isSpectator() || !player.currentScreenHandler.getCursorStack().isEmpty())return;
        if(player.currentScreenHandler!=player.playerScreenHandler && !(client.currentScreen instanceof CreativeInventoryScreen))return;
        player.currentScreenHandler=player.playerScreenHandler;
        client.setScreen(new UnifiedInventoryScreen(player));
    }
}
