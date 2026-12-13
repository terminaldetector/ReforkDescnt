package com.terminaldetector.drmd.client.portal;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.List;
import java.util.function.Supplier;

/** A loaded terrain view after Iris has completed the main world. Owns no Iris pipeline, camera or world targets. */
public final class PortalShaderBridge {
    private static ShaderProgram sceneShader;
    private static ExitTerrainMesh scene;
    private static ExitTerrainMesh guidedScene;
    private static boolean guidedSuspended;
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
        releaseSurface();
        releaseGuided();
    }

    public static void releaseGuided() {
        if (guidedScene != null) guidedScene.close();
        guidedScene = null;
        guidedSuspended = false;
    }

    static void releaseSurface() {
        if (scene != null) scene.close();
        scene = null;
        suspended = false;
    }

    /** The normal client block update invalidates only the nearby mesh tiles, including shared faces. */
    public static void blockChanged(BlockPos pos) {
        if (scene != null) scene.blockChanged(pos);
        if (guidedScene != null) guidedScene.blockChanged(pos);
    }

    static boolean draw(OffscreenWorldView.Frame frame, Vec3d eye, Vec3d plane, Vec3d normal, Matrix4f view,
                        Matrix4f clipped, List<PortalTransform.Vec3[]> apertures, boolean prism) {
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
            scene = move(scene, mc.world, center);
            scene.prepare();
            if (!scene.hasLoadedTiles()) return false;
            drawTerrain(state, frame, target, scene, eye, plane, view, clipped);
            state.restoreTargets();
            if (frame.sceneDepth() != 0) state.plainSampler(1);
            boolean drawn = SurfaceComposite.draw(target,frame.projection(),frame.position(),frame.camera().getPos(),apertures,frame.sceneDepth(),prism);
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
    /** A missile's private moving 24³ window. Portal and mirror caches retain their own geometry. */
    public static boolean captureGuided(OffscreenWorldView.Frame frame, Supplier<Framebuffer> output,
                                        Vec3d eye, Vec3d forward, Matrix4f view, Matrix4f projection) {
        if (!packActive || guidedSuspended || sceneShader == null) return false;
        var mc = MinecraftClient.getInstance();
        if (mc.world == null) return false;
        try (var state = new OffscreenGlState()) {
            var main = mc.getFramebuffer();
            if (state.drawFramebuffer() != main.fbo || !state.coversTarget(main.textureWidth,main.textureHeight)) return false;
            var center = BlockPos.ofFloored(eye.add(forward.multiply(10)));
            guidedScene = move(guidedScene, mc.world, center);
            guidedScene.prepare();
            if (!guidedScene.hasLoadedTiles()) return false;
            drawTerrain(state, frame, output.get(), guidedScene, eye, eye, view, projection);
            DiagTrace.count("view.guided.loadedTerrain");
            return true;
        } catch (RuntimeException | LinkageError failure) {
            guidedSuspended = true;
            com.terminaldetector.drmd.DescentMod.LOGGER.warn("Guided terrain video suspended until link or shader reload", failure);
            return false;
        }
    }

    private static ExitTerrainMesh move(ExitTerrainMesh mesh, ClientWorld world, BlockPos center) {
        if (mesh != null && mesh.inWorld(world)) {
            mesh.follow(center);
            return mesh;
        }
        if (mesh != null) mesh.close();
        return new ExitTerrainMesh(world, center);
    }

    private static void drawTerrain(OffscreenGlState state, OffscreenWorldView.Frame frame, Framebuffer target,
                                    ExitTerrainMesh mesh, Vec3d eye, Vec3d skyAt, Matrix4f view, Matrix4f projection) {
        var mc = MinecraftClient.getInstance();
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
        Vec3d sky = mc.world.getSkyColor(skyAt, frame.tickCounter().getTickDelta(false));
        GL30.glClearBufferfv(GL11.GL_COLOR,0,new float[]{(float)sky.x,(float)sky.y,(float)sky.z,1});
        GL30.glClearBufferfv(GL11.GL_DEPTH,0,new float[]{1});
        if (mesh == scene)
            com.terminaldetector.drmd.client.render.SubspacePrism.preview(frame, eye, skyAt, view);
        int previousAtlas = RenderSystem.getShaderTexture(0);
        int previousLightmap = RenderSystem.getShaderTexture(2);
        try {
            state.plainSampler(2);
            frame.lightmap().enable();
            RenderSystem.setShaderTexture(0, SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
            mesh.draw(sceneShader, eye, view, projection);
        } finally {
            RenderSystem.setShaderTexture(0,previousAtlas);
            RenderSystem.setShaderTexture(2,previousLightmap);
        }
    }
}
