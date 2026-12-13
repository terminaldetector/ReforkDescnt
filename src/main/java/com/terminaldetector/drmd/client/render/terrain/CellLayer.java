package com.terminaldetector.drmd.client.render.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.render.*;
import net.minecraft.util.Identifier;

/** Sampler1 replaces the overlay only for this draw. UV1 carries the sprite size. */
final class CellLayer extends RenderLayer {
    private static net.minecraft.client.gl.ShaderProgram program;
    static final CellAtlas ATLAS = new CellAtlas();
    static final CellLayer INSTANCE = new CellLayer(of("drmd_cell_phases",
            VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, VertexFormat.DrawMode.QUADS,
            16384, false, false, MultiPhaseParameters.builder()
                    .texture(MIPMAP_BLOCK_ATLAS_TEXTURE)
                    .program(new RenderPhase.ShaderProgram(() -> program))
                    .lightmap(ENABLE_LIGHTMAP).overlay(DISABLE_OVERLAY_COLOR).build(false)));
    private static boolean reported;

    private CellLayer(RenderLayer nativeLayer) {
        super("drmd_cell", nativeLayer.getVertexFormat(), nativeLayer.getDrawMode(),
                nativeLayer.getExpectedBufferSize(), false, false,
                nativeLayer::startDrawing, nativeLayer::endDrawing);
    }

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(ctx -> {
            program = null;
            reported = false;
            ATLAS.close();
            try {
                ctx.register(Identifier.of("drmd", "hyrender_cell"),
                        VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, shader -> program = shader);
            } catch (RuntimeException failure) {
                DescentMod.LOGGER.warn("HyRender cell shader unavailable, using rigid meshes", failure);
            }
        });
    }

    static boolean ready() { return program != null; }

    @Override public void draw(BuiltBuffer buffer) {
        int previous = RenderSystem.getShaderTexture(1);
        try {
            // A layer change may flush multiple times in one frame. Submit the exact
            // masks acquired so far before any queued proxy can sample its page.
            ATLAS.flush();
            RenderSystem.setShaderTexture(1, ATLAS.texture());
            super.draw(buffer);
            if (!reported) {
                DescentMod.LOGGER.info("HyRender direct cell draw complete, {} resident masks", ATLAS.size());
                reported = true;
            }
        } finally {
            RenderSystem.setShaderTexture(1, previous);
        }
    }
}
