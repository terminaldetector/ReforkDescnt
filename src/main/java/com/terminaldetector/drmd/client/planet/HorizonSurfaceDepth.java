package com.terminaldetector.drmd.client.planet;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.gl.ShaderProgram;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/** Resolve folds inside and between terrain pages in source space. The compressed
 * projection has practically no depth precision near its asymptote. The main
 * framebuffer and the DH texture remain read-only throughout the resolve. */
public final class HorizonSurfaceDepth {
    private static final float[] CLEAR = {1, 0, 0, 0};
    private static int framebuffer, texture, width, height;
    private static boolean failed;

    private HorizonSurfaceDepth() {}

    static void register() {
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(HorizonSurfaceDepth::release));
    }

    private static void release() {
        if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
        if (texture != 0) GlStateManager._deleteTexture(texture);
        framebuffer = texture = 0;
        failed = false;
    }

    // One 32-bit float per pixel, up to 32 MiB. Larger or unsupported targets
    // keep the existing page ordering and still use the DH transition.
    private static boolean prepare(int w, int h) {
        if (w <= 0 || h <= 0 || (long) w * h > 8_388_608 || failed) return false;
        if (texture != 0 && w == width && h == height) return true;
        release();
        width = w;
        height = h;
        framebuffer = GL30.glGenFramebuffers();
        texture = GL11.glGenTextures();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT32F, w, h, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (ByteBuffer)null);
        GlStateManager._bindTexture(0);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, texture, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status == GL30.GL_FRAMEBUFFER_COMPLETE) return true;
        release();
        failed = true;
        DescentMod.LOGGER.warn("Voxel Horizons private depth target unavailable ({}), retaining page order", status);
        return false;
    }

    static int capture(Matrix4f view, OffscreenGlState saved, int w, int h) {
        return capture(saved,w,h,HorizonShader.program(),() -> HorizonVertexBuffer.drawTerrain(view));
    }

    /** The belt and terrain are resolved sequentially. Both consume the texture
     * immediately, before another capture can replace it or resize its target. */
    public static int capture(OffscreenGlState saved,int w,int h,ShaderProgram shader,Runnable draw) {
        try {
            if (!prepare(w, h)) return 0;
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            RenderSystem.disableScissor();
            RenderSystem.depthFunc(GL11.GL_LESS);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            GL30.glClearBufferfv(GL11.GL_DEPTH, 0, CLEAR);
            shader.addSampler("HorizonDepth", 0);
            shader.getUniform("SurfacePass").set(1);
            draw.run();
            return texture;
        } finally {
            saved.restoreTargets();
            RenderSystem.depthFunc(saved.depthFunction());
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            shader.getUniform("SurfacePass").set(0);
        }
    }
}
