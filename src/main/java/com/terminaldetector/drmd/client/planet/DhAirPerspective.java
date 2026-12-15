package com.terminaldetector.drmd.client.planet;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.client.sky.RegionalCloudRenderer;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL45;
import java.lang.reflect.Field;

/** DH projects to a different near/far interval from the native scene. Its own
 * depth is sampled in place, only after a verified copy to this camera's target. */
public final class DhAirPerspective {
    private static ShaderProgram shader;
    private static Projection layout;
    private static float a,b,invX,invY;
    private static boolean available;
    private DhAirPerspective() {}

    private record Projection(Field matrix, Field xx, Field yy, Field zz, Field zw, Field wz, Field ww) {
        static Projection of(Object params) throws ReflectiveOperationException {
            var matrix=params.getClass().getField("dhProjectionMatrix");
            var type=matrix.get(params).getClass();
            return new Projection(matrix,type.getField("m00"),type.getField("m11"),type.getField("m22"),
                    type.getField("m23"),type.getField("m32"),type.getField("m33"));
        }
    }

    static void capture(Object params) {
        available=false;
        if (params==null) return;
        try {
            if (layout==null || !layout.matrix.getDeclaringClass().isInstance(params))
                layout=Projection.of(params);
            Object m=layout.matrix.get(params);
            if (m==null || layout.ww.getFloat(m)!=0) return;
            float zw=layout.zw.getFloat(m), wz=layout.wz.getFloat(m);
            a=layout.zz.getFloat(m);
            b=zw==-1 ? wz : wz==-1 ? zw : Float.NaN;
            invX=1/layout.xx.getFloat(m);
            invY=1/layout.yy.getFloat(m);
            available=b!=0 && Float.isFinite(a+b+invX+invY);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Optional adapter. Do not infer a projection from the game camera.
        }
    }

    private static float clipSpan() {
        var caps = GL.getCapabilities();
        boolean zero = (caps.OpenGL45 || caps.GL_ARB_clip_control)
                && GL11.glGetInteger(GL45.GL_CLIP_DEPTH_MODE) == GL45.GL_ZERO_TO_ONE;
        return zero ? 1f : 2f;
    }

    /** Pass only the current verified DH projection. A zero numerator means
     * unknown layout, so the cloud pass then leaves all occupied pixels alone. */
    public static void setCloudDepth(ShaderProgram cloud, boolean verified) {
        boolean valid = verified && available;
        cloud.getUniform("CloudDepth").set(valid ? a : 0f, valid ? b : 0f, clipSpan());
    }

    /** Both passes reconstruct distances along the original DH ray, in blocks. */
    static void setHorizonDepth(ShaderProgram horizon, boolean verified, int horizontal, int vertical) {
        boolean valid = verified && available;
        horizon.getUniform("DhProjection").set(valid ? a : 0f, valid ? b : 0f,
                valid ? invX : 0f, valid ? invY : 0f);
        horizon.getUniform("DhRange").set((float)horizontal, (float)vertical, valid ? clipSpan() : 0f);
    }

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(ctx -> ctx.register(
                Identifier.of("drmd","dh_air"), VertexFormats.POSITION, value -> shader=value));
        WorldRenderEvents.BEFORE_ENTITIES.register(ctx -> {
            var client=MinecraftClient.getInstance();
            float strength=RegionalCloudRenderer.haze(ctx.world());
            if (!available || shader==null || strength<=.001f || !RegionalCloudRenderer.active(ctx.world())) return;
            var depth=DhTerrainCoverage.depth(client);
            if (depth==null) return;
            var main=client.getFramebuffer();
            try (var state=new OffscreenGlState()) {
                if (state.drawFramebuffer()!=main.fbo || !state.coversTarget(main.textureWidth,main.textureHeight)) return;
                var colour=RegionalCloudRenderer.ambient(ctx.world());
                state.plainSampler(0);
                shader.addSampler("DhTerrainDepth",depth.texture());
                shader.getUniform("Projection").set(a,b,invX,invY);
                shader.getUniform("Target").set((float)main.textureWidth,(float)main.textureHeight,
                        depth.farDepth(),clipSpan());
                shader.getUniform("Air").set((float)colour.x,(float)colour.y,(float)colour.z,strength);
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(false);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
                RenderSystem.setShader(() -> shader);
                var out=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION);
                out.vertex(-1,-1,1);
                out.vertex(3,-1,1);
                out.vertex(-1,3,1);
                BufferRenderer.drawWithGlobalProgram(out.end());
            } finally {
                shader.addSampler("DhTerrainDepth",-1);
            }
        });
    }
}
