package com.terminaldetector.drmd.forge.client.rendering.v1;

import net.minecraft.client.gui.LayeredDrawer;
import net.minecraft.util.Identifier;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.client.gui.overlay.ForgeLayeredDraw;

import java.util.ArrayList;
import java.util.List;

public final class HudRenderCallback {
    public static final HudRenderCallback EVENT = new HudRenderCallback();
    private final List<LayeredDrawer.Layer> layers = new ArrayList<>();

    private HudRenderCallback() {}

    public void register(LayeredDrawer.Layer layer) {
        layers.add(layer);
    }

    public static void addLayer(AddGuiOverlayLayersEvent event) {
        event.getLayeredDraw().add(ForgeLayeredDraw.POST_SLEEP_STACK, Identifier.of("drmd", "flight_overlay"),
                (draw, ticks) -> {
                    for (var layer : EVENT.layers) layer.render(draw, ticks);
                });
    }
}
