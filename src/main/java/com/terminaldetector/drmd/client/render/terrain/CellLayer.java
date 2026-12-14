package com.terminaldetector.drmd.client.render.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.render.*;
import net.minecraft.util.Identifier;

/** Sampler1 replaces the overlay only for this draw. UV1 carries the sprite size or the cut sprite origin. */
final class CellLayer extends RenderLayer {
    private static net.minecraft.client.gl.ShaderProgram program;
    static final CellAtlas ATLAS = new CellAtlas();
    static final CellLayer INSTANCE = new CellLayer(of("drmd_cell_phases",
            VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, VertexFormat.DrawMode.QUADS,
            16384, false, false, MultiPhaseParameters.builder()
                    .texture(MIPMAP_BLOCK_ATLAS_TEXTURE)
                    .program(new RenderPhase.ShaderProgram(() -> program))
                    .lightmap(ENABLE_LIGHTMAP).overlay(DISABLE_OVERLAY_COLOR).build(false)));
    private static final CellView DRAW_VIEW = new CellView();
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
                        VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, shader -> {
                            if (shader.getUniform("CellEye") != null) program = shader;
                            else DescentMod.LOGGER.warn("HyRender cell shader lacks CellEye, using rigid meshes");
                        });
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
            var eye = DRAW_VIEW.perspectiveEye(RenderSystem.getProjectionMatrix(), RenderSystem.getModelViewMatrix());
            // Only perspective draws are enqueued. Components stay in the same
            // camera-relative frame as Position, even for distant terrain.
            if (eye != null) program.getUniform("CellEye").set(eye.x(), eye.y(), eye.z());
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
