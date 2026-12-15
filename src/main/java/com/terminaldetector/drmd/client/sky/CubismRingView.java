package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.world.orbit.CitadelPier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** One static mesh for the six real decks, in the same Earth-centred coordinates as CubismEarthMesh. */
final class CubismRingView {
    private static ShaderProgram program;
    private static VertexBuffer mesh;
    private static PlanetScale uploaded;
    private static boolean failed;
    private CubismRingView() {}

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(ctx -> ctx.register(
                Identifier.of("drmd", "cubism_halo"), VertexFormats.POSITION_COLOR, shader -> program = shader));
    }

    static void release() {
        if (mesh != null) mesh.close();
        mesh = null;
        uploaded = null;
        failed = false;
    }

    static void draw(ClientWorld world, PlanetScale scale, Matrix4f view, Matrix4f projection,
                     float delta, Vec3d eye, float exposure) {
        if (program == null || failed) return;
        double y = eye.y - scale.earthCenterY();
        double radius = EarthHalo.radius(scale), earth = scale.earthRadius();
        double distance = Math.sqrt(eye.x*eye.x + eye.z*eye.z + y*y);
        if (!(distance > earth - 20)) return;
        // The two tangent lengths bound every visible segment. Skip all GL work at the north
        // pole while the equator is still entirely hidden behind the Earth.
        double edge = radius + EarthHalo.WIDTH * .5;
        double reach = Math.sqrt(Math.max(0, distance*distance - earth*earth)) +
                Math.sqrt(Math.max(0, edge*edge + 256*256 - earth*earth));
        if (Math.abs(y) > reach + 256) return;

        try (var state = new OffscreenGlState()) {
            if (uploaded != scale) {
                release();
                mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
                mesh.bind();
                var buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
                build(buffer, scale);
                mesh.upload(buffer.end());
                uploaded = scale;
            }
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1,1,1,exposure);
            double sun = world.getSkyAngle(delta) * 2 * Math.PI;
            float transition = Math.clamp(MinecraftClient.getInstance().options.getClampedViewDistance()*12f, 24f, 90f);
            program.getUniform("EarthEye").set((float)eye.x,(float)y,(float)eye.z);
            program.getUniform("EarthSun").set((float)-Math.sin(sun),(float)Math.cos(sun),0f);
            program.getUniform("Dimensions").set((float)earth,(float)radius,EarthHalo.WIDTH * .5f,transition);
            mesh.bind();
            mesh.draw(view, projection, program);
        } catch (RuntimeException | LinkageError error) {
            release();
            failed = true;
            DiagProblems.record("sky", "Orbital decks unavailable: " + error);
        }
    }

    // PositionColor's alpha byte marks the surface class for the material shader.
    private static final int MAIN = 0x0191a8ae, AUX = 0x026d858d, EDGE = 0x0349737d;
    private static final int STEEL = 0x04536776, SHELL = 0x04aabfbe, LAMP = 0x0553edff;

    private static void build(BufferBuilder b, PlanetScale scale) {
        double r = EarthHalo.radius(scale), w = EarthHalo.WIDTH * .5;
        double deck = EarthHalo.deckY(scale) - scale.earthCenterY();
        for (int i=0; i<EarthHalo.SECTORS; ++i) {
            double angle = i * (Math.PI * 2 / EarthHalo.SECTORS);
            double half = EarthHalo.halfArc(i);
            int count = (int)Math.ceil(half * 2 * r / 384);
            for (int step=0; step<count; ++step) {
                double a = angle - half + step * 2 * half / count;
                double z = angle - half + (step+1) * 2 * half / count;
                double ax = Math.cos(a), az = Math.sin(a), bx = Math.cos(z), bz = Math.sin(z);
                int surface = i%2 == 0 ? MAIN : AUX;
                strip(b,ax,az,bx,bz,r-w,deck+1,r+w,deck+1,surface);
                strip(b,ax,az,bx,bz,r-w,deck-12,r+w,deck-12,surface+0x05000000);
                for (int side=-1; side<=1; side+=2)
                    strip(b,ax,az,bx,bz,r+side*w,deck-12,r+side*w,deck+16,EDGE);
            }
        }
        for (int i=0; i<EarthHalo.SECTORS; ++i) {
            citadel(b, EarthHalo.centerX(scale,i)+.5, deck, EarthHalo.centerZ(scale,i)+.5, i==0);
        }
    }

    private static void strip(BufferBuilder b, double ax,double az,double bx,double bz,
                              double r,double h,double s,double k,int material) {
        point(b,ax*r,h,az*r,material);
        point(b,bx*r,h,bz*r,material);
        point(b,bx*s,k,bz*s,material);
        point(b,ax*s,k,az*s,material);
    }

    private static void citadel(BufferBuilder b, double x, double y, double z, boolean active) {
        if (!active) {
            octagon(b,x,z,0,53,y+1,y+127,STEEL);
            for (int i=0;i<4;i++) {
                int h = 188 - 18*i;
                octagon(b,x+((i&1)==0?-74:74),z+((i&2)==0?-74:74),0,18,y+1,y+h,SHELL);
            }
            return;
        }
        octagon(b,x,z,0,23,y-76,y,STEEL);
        octagon(b,x,z,0,28,y,y+193,SHELL);
        octagon(b,x,z,0,42,y+193,y+205,STEEL);
        for (int side=-1;side<=1;side+=2) {
            box(b,x,z+side*13,2,2,y+205,y+245,LAMP);
            octagon(b,x+side*124,z,0,22,y,y+(side<0?81:113),STEEL);
            octagon(b,x,z+side*124,0,22,y,y+113,STEEL);
        }
        for (int axis=0;axis<2;axis++) for (int side=-1;side<=1;side+=2) {
            int dx=axis==0?side:0, dz=axis==1?side:0;
            int r=CitadelPier.BERTH;
            double base=y+CitadelPier.DECK, cx=x+dx*r, cz=z+dz*r;
            box(b,x+dx*204,z+dz*204,dx==0?7:28,dz==0?7:28,base-4,base+12,STEEL);
            box(b,cx,cz,dx==0?CitadelPier.HALF:32,dz==0?CitadelPier.HALF:32,base-9,base+1,SHELL);
            for (int flank=-1;flank<=1;flank+=2)
                box(b,cx+dz*flank*29,cz+dx*flank*29,dx==0?7:20,dz==0?7:20,base+25,base+29,LAMP);
        }
        for (int level=32;level<=64;level+=32) {
            box(b,x,z,176,7,y+level,y+level+12,SHELL);
            box(b,x,z,7,176,y+level,y+level+12,SHELL);
            int r = level==32 ? 68 : 138;
            octagon(b,x,z,r,r+18,y+level,y+level+13,SHELL);
        }
    }

    private static void octagon(BufferBuilder b,double x,double z,int inner,int outer,double lo,double hi,int color) {
        double[] u={1,.4,-.4,-1,-1,-.4,.4,1}, v={.4,1,1,.4,-.4,-1,-1,-.4};
        for(int i=0;i<8;i++){
            int j=(i+1)&7;
            double a=x+outer*u[i], c=z+outer*v[i], d=x+outer*u[j], e=z+outer*v[j];
            point(b,a,lo,c,color); point(b,d,lo,e,color); point(b,d,hi,e,color); point(b,a,hi,c,color);
            for(int side=0;side<2;side++){
                double y=side==0?lo:hi;
                point(b,a,y,c,color); point(b,d,y,e,color);
                point(b,x+inner*u[j],y,z+inner*v[j],color); point(b,x+inner*u[i],y,z+inner*v[i],color);
            }
        }
    }

    private static void box(BufferBuilder b,double x,double z,int w,int d,double bottom,double top,int color) {
        double x0=x-w,x1=x+w,z0=z-d,z1=z+d;
        for (int side=0;side<2;side++) {
            double a=side==0?x0:x1,c=side==0?z0:z1,h=side==0?bottom:top;
            point(b,a,bottom,z0,color); point(b,a,bottom,z1,color);
            point(b,a,top,z1,color); point(b,a,top,z0,color);
            point(b,x0,bottom,c,color); point(b,x1,bottom,c,color);
            point(b,x1,top,c,color); point(b,x0,top,c,color);
            point(b,x0,h,z0,color); point(b,x1,h,z0,color);
            point(b,x1,h,z1,color); point(b,x0,h,z1,color);
        }
    }

    private static void point(BufferBuilder b, double x,double y,double z,int color) {
        b.vertex((float)x,(float)y,(float)z).color(color);
    }
}
