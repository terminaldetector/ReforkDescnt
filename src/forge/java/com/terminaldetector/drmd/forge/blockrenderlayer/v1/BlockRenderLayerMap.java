package com.terminaldetector.drmd.forge.blockrenderlayer.v1;

import com.terminaldetector.drmd.forge.client.ForgeClient;
import net.minecraft.block.Block;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;

/** Install legacy layer choices once the block registry is ready, on the client thread. */
public enum BlockRenderLayerMap {
    INSTANCE;

    @SuppressWarnings("removal")
    public void putBlocks(RenderLayer layer, Block... blocks) {
        ForgeClient.enqueueSetup(() -> {
            for (Block block : blocks) RenderLayers.setRenderLayer(block, layer);
        });
    }
}
