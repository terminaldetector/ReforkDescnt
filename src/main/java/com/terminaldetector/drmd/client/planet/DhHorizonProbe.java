package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL45;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

/**
 * Explicit diagnostics (-Ddrmd.horizonProbe=true) for the copied DH pass only.
 * Coverage is measured in the DH depth attachment, before our supplementary
 * terrain, stations or HUD. No readback, reflection or GL allocation in play.
 */
final class DhHorizonProbe {
    private static final boolean ENABLED = Boolean.getBoolean("drmd.horizonProbe");
    private static long last;
    private static boolean failed;
    private DhHorizonProbe() {}

    static void inspect(Object params, DistantHorizonsCompat.Depth depth) {
        if (!ENABLED || failed || depth == null) return;
        long now = System.nanoTime();
        if (last != 0 && now-last < 8_000_000_000L) return;
        last=now;
        if (!GL11.glIsTexture(depth.texture()) || GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING)!=0
                || GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH)!=0 || GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS)!=0
                || GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS)!=0 || GL11.glGetInteger(GL11.GL_PACK_SWAP_BYTES)!=0) return;

        int previous=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        FloatBuffer pixels=null;
        try {
            Object mat=params.getClass().getField("dhProjectionMatrix").get(params);
            Class<?> type=mat.getClass();
            float a=type.getField("m22").getFloat(mat), b=type.getField("m23").getFloat(mat);
            float c=type.getField("m32").getFloat(mat), d=type.getField("m33").getFloat(mat);
            // DH has shipped both row-major and column-major public matrix adapters.
            float translation = b==-1f ? c : c==-1f ? b : Float.NaN;
            if (d!=0) translation=Float.NaN;
            var caps=GL.getCapabilities();
            boolean zeroToOne=(caps.OpenGL45 || caps.GL_ARB_clip_control)
                    && GL11.glGetInteger(GL45.GL_CLIP_DEPTH_MODE)==GL45.GL_ZERO_TO_ONE;
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,depth.texture());
            int w=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_WIDTH);
            int h=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_HEIGHT);
            if (w<1 || h<1 || (long)w*h>8_388_608L || (w%2!=0 && GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT)>4)) return;
            pixels=MemoryUtil.memAllocFloat(w*h);
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D,0,GL11.GL_DEPTH_COMPONENT,GL11.GL_FLOAT,pixels);
            var sample=measure(pixels,depth.farDepth(),a,translation,zeroToOne);
            var eye=MinecraftClient.getInstance().gameRenderer.getCamera().getPos();
            DescentMod.LOGGER.info("[HyRender DH] eye=({},{},{}) pixels={}/{} forwardMax={}m >=1km={} >=5km={} >=10km={} projection=({},{};{},{}), zeroToOne={}, clear={}",
                    Math.floor(eye.x),Math.floor(eye.y),Math.floor(eye.z),sample.occupied(),w*h,
                    sample.farthest(),sample.km1(),sample.km5(),sample.km10(),a,b,c,d,zeroToOne,depth.farDepth());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unsupported) {
            failed=true;
            DescentMod.LOGGER.warn("DH depth diagnostics unavailable in this runtime",unsupported);
        } finally {
            if (pixels!=null) MemoryUtil.memFree(pixels);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,previous);
        }
    }

    record Sample(int occupied, int farthest, int km1, int km5, int km10) {}

    // z is along the camera's forward axis, a lower bound on distance along
    // an off-centre ray. Empty depth or invalid projections never count as range.
    static Sample measure(FloatBuffer values,float clear,float a,float translation,boolean zeroToOne) {
        int occupied=0, far=-1, one=0, five=0, ten=0;
        for (int i=values.position();i<values.limit();i++) {
            float v=values.get(i);
            if (v==clear || !Float.isFinite(v) || v<0 || v>1) continue;
            occupied++;
            double z=translation/(a+(zeroToOne ? (double)v : 2.0*v-1.0));
            if (z<=0 || !Double.isFinite(z)) continue;
            far=Math.max(far,(int)z);
            if (z>=1_000) one++;
            if (z>=5_000) five++;
            if (z>=10_000) ten++;
        }
        return new Sample(occupied,far,one,five,ten);
    }
}
