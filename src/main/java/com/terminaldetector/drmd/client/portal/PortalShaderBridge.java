package com.terminaldetector.drmd.client.portal;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.diag.DiagTrace;
import net.fabricmc.fabric.api.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.List;

/** A loaded terrain view after Iris has completed the main world. Owns no Iris pipeline, camera or world targets. */
public final class PortalShaderBridge {
    private static ShaderProgram sceneShader;
    private static ExitTerrainMesh scene;
    private static boolean used;
    private static boolean suspended;
    private static boolean packActive;
    private PortalShaderBridge() {}

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(context -> context.register(Identifier.of("drmd","portal_exit"),
            VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL, shader -> {
                release();
                sceneShader = shader;
            }));
    }

    static void beginFrame(boolean active) {
        if (active != packActive) release();
        packActive = active;
        used = false;
    }

    static void release() {
        if (scene != null) scene.close();
        scene = null;
        suspended = false;
    }

    /** The normal client block update invalidates only the nearby mesh tiles, including shared faces. */
    public static void blockChanged(BlockPos pos) {
        if (scene != null) scene.blockChanged(pos);
    }

    static boolean draw(OffscreenWorldView.Frame frame, Vec3d eye, Vec3d plane, Vec3d normal, Matrix4f view,
                        Matrix4f clipped, List<PortalTransform.Vec3[]> apertures) {
        if (used || suspended || sceneShader == null || plane == null || normal == null) return false;
        var mc = MinecraftClient.getInstance();
        if (mc.world == null) return false;
        used = true;
        try (var state = new OffscreenGlState()) {
            var main = mc.getFramebuffer();
            // Iris has returned to the completed scene at this hook. Never draw the apertures into a shadow/G-buffer.
            if (state.drawFramebuffer() != main.fbo || !state.coversTarget(main.textureWidth,main.textureHeight)) return false;
            var target = MirrorFramebuffer.get();
            if (target == null) return false;
            BlockPos center = BlockPos.ofFloored(plane.add(normal.multiply(6)));
            if (scene == null || !scene.matches(mc.world, center)) {
                if (scene != null) scene.close();
                scene = new ExitTerrainMesh(mc.world, center);
            }
            scene.prepare();
            if (!scene.hasLoadedTiles()) return false;
            state.plainSampler(0);
            target.beginWrite(true);
            RenderSystem.disableScissor();
            RenderSystem.colorMask(true,true,true,true);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
            Vec3d sky = mc.world.getSkyColor(plane, frame.tickCounter().getTickDelta(false));
            GL30.glClearBufferfv(GL11.GL_COLOR,0,new float[]{(float)sky.x,(float)sky.y,(float)sky.z,1});
            GL30.glClearBufferfv(GL11.GL_DEPTH,0,new float[]{1});
            int previousAtlas = RenderSystem.getShaderTexture(0);
            int previousLightmap = RenderSystem.getShaderTexture(2);
            try {
                state.plainSampler(2);
                frame.lightmap().enable();
                RenderSystem.setShaderTexture(0, SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
                scene.draw(sceneShader, eye, view, clipped);
            } finally {
                RenderSystem.setShaderTexture(0,previousAtlas);
                RenderSystem.setShaderTexture(2,previousLightmap);
            }
            state.restoreTargets();
            boolean drawn = SurfaceComposite.draw(target,frame.projection(),frame.position(),frame.camera().getPos(),apertures);
            if (drawn) {
                DiagTrace.count("view.drawn");
                DiagTrace.count("view.shader.loadedTerrain");
            }
            return drawn;
        } catch (RuntimeException | LinkageError failure) {
            suspended = true;
            com.terminaldetector.drmd.DescentMod.LOGGER.warn("Shader-pack exit terrain suspended until world/pack reload", failure);
            return false;
        }
    }
}
