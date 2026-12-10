package com.terminaldetector.drmd.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.cloud.CloudRenderCompatibility;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.BufferRenderer;
import org.lwjgl.opengl.*;

/** Restores the actual caller-owned framebuffer, raster, samplers and shader after private draws. */
public final class OffscreenGlState implements AutoCloseable {
    private final int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int renderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int activeBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    private final int vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
    private final int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
    private final int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
    private final int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    private final int[] viewport = new int[4], scissorBox = new int[4], polygon = new int[2], colours = new int[4];
    private final boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
    private final boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    private final boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    private final boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
    private final CloudRenderCompatibility.SamplerApi samplerApi = CloudRenderCompatibility.samplerApi(
        GL.getCapabilities().OpenGL33, GL.getCapabilities().GL_ARB_sampler_objects);
    private final ShaderProgram shader = RenderSystem.getShader();
    private final float[] modulator = RenderSystem.getShaderColor().clone();
    private final int[] bindings = new int[3], samplerBindings = new int[3];

    public OffscreenGlState() {
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
        GL11.glGetIntegerv(GL11.GL_POLYGON_MODE, polygon);
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, colours);
        if (polygon[0] != polygon[1] && (GL11.glGetInteger(GL32.GL_CONTEXT_PROFILE_MASK) & GL32.GL_CONTEXT_CORE_PROFILE_BIT) != 0)
            throw new IllegalStateException("Unsupported split core polygon mode");
        for (int unit = 0; unit < bindings.length; unit++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            bindings[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            if (samplerApi != CloudRenderCompatibility.SamplerApi.NONE)
                samplerBindings[unit] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        }
        GlStateManager._activeTexture(active);
    }

    public int depthFunction() { return depthFunc; }
    public int drawFramebuffer() { return draw; }

    public boolean coversTarget(int width, int height) {
        return viewport[0] == 0 && viewport[1] == 0 && viewport[2] == width && viewport[3] == height;
    }

    private void bindSampler(int unit, int value) {
        if (samplerApi == CloudRenderCompatibility.SamplerApi.CORE_33) GL33.glBindSampler(unit, value);
        else if (samplerApi == CloudRenderCompatibility.SamplerApi.ARB) ARBSamplerObjects.glBindSampler(unit, value);
    }

    public void plainSampler(int unit) { bindSampler(unit, 0); }

    public void restoreTargets() {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
        RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        GlStateManager._scissorBox(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
        if (scissor) RenderSystem.enableScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
        else RenderSystem.disableScissor();
    }

    @Override public void close() {
        restoreTargets();
        RenderSystem.depthFunc(depthFunc);
        RenderSystem.depthMask(depthWrite);
        if (depthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
        if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
        RenderSystem.colorMask(colours[0] != 0, colours[1] != 0, colours[2] != 0, colours[3] != 0);
        if (polygon[0] == polygon[1]) GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, polygon[0]);
        else {
            GL11.glPolygonMode(GL11.GL_FRONT, polygon[0]);
            GL11.glPolygonMode(GL11.GL_BACK, polygon[1]);
        }
        for (int unit = 0; unit < bindings.length; unit++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            GlStateManager._bindTexture(bindings[unit]);
            bindSampler(unit, samplerBindings[unit]);
        }
        GlStateManager._activeTexture(active);
        GlStateManager._bindTexture(activeBinding);
        BufferRenderer.resetCurrentVertexBuffer();
        GlStateManager._glBindVertexArray(vertexArray);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        RenderSystem.setShaderColor(modulator[0], modulator[1], modulator[2], modulator[3]);
        RenderSystem.setShader(() -> shader);
        GlStateManager._glUseProgram(program);
    }
}
