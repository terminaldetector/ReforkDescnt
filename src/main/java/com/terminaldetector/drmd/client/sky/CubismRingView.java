package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.client.planet.HorizonSurfaceDepth;
import com.terminaldetector.drmd.world.orbit.HaloWorks;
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

/** One static mesh for the four real decks, in the same Earth-centred coordinates as CubismEarthMesh. */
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
            // Far sky stays at clear depth. Resolve only where individual ribs,
            // bridges and deck openings can overlap at more than a few pixels.
            var main=MinecraftClient.getInstance().getFramebuffer();
            int w=main.textureWidth, h=main.textureHeight;
            var pass=program.getUniform("SurfacePass");
            pass.set(0);
            mesh.bind();
            try {
                if (Math.hypot(Math.hypot(eye.x,eye.z)-radius,y)<16384
                        && main.fbo==state.drawFramebuffer() && state.coversTarget(w,h)) {
                    state.plainSampler(0);
                    int depth=HorizonSurfaceDepth.capture(state,w,h,program,() -> mesh.draw(view,projection,program));
                    RenderSystem.depthFunc(GL11.GL_LEQUAL);
                    if (depth!=0) {
                        program.addSampler("HorizonDepth",depth);
                        pass.set(2);
                    }
                }
                mesh.draw(view,projection,program);
            } finally {
                program.addSampler("HorizonDepth",-1);
                pass.set(0);
            }
        } catch (RuntimeException | LinkageError error) {
            release();
            failed = true;
            DiagProblems.record("sky", "Orbital decks unavailable: " + error);
        }
    }

    // PositionColor's alpha byte marks the surface class for the material shader.
    private static final int MAIN = 0x01315450, AUX = 0x022d4847, EDGE = 0x03225a59;
    private static final int STEEL = 0x04445865, SHELL = 0x04929f9f, LAMP = 0x0540adb4;
    private static final int PAD = 0x0d3d4d53, GALLERY = 0x0e637981, CROWN = 0x0f6b797d;
    private static final int PLATING = 0x08333e49, TRIM = 0x08a76337;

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
                int surface = i==0 ? MAIN : AUX;
                strip(b,ax,az,bx,bz,r-w,deck+1,r+w,deck+1,surface);
                strip(b,ax,az,bx,bz,r-w,deck-12,r+w,deck-12,surface+0x05000000);
                for (int side=-1; side<=1; side+=2) {
                    double outer=r+side*w, inner=outer-side*12;
                    strip(b,ax,az,bx,bz,outer,deck-12,outer,deck+17,EDGE);
                    strip(b,ax,az,bx,bz,inner,deck+1,inner,deck+17,EDGE);
                    strip(b,ax,az,bx,bz,outer,deck+17,inner,deck+17,EDGE);
                }
            }
        }
        for (int i=0; i<EarthHalo.SECTORS; ++i) {
            double x=EarthHalo.centerX(scale,i), z=EarthHalo.centerZ(scale,i);
            if (i==0) citadel(b,x+.5,deck,z+.5);
            else {
                octagon(b,x+.5,z+.5,0,20,deck-40,deck-12,STEEL);
                if (HaloWorks.ruined(i)) ruin(b,x+.5,deck,z+.5,i);
            }
            for (var p : HaloWorks.parts(i))
                cuboid(b,x+p.x0(),x+p.x1()+1,z+p.z0(),z+p.z1()+1,
                        deck+p.h0(),deck+p.h1()+1,material(p.skin()));
        }
    }

    private static void strip(BufferBuilder b, double ax,double az,double bx,double bz,
                              double r,double h,double s,double k,int material) {
        point(b,ax*r,h,az*r,material);
        point(b,bx*r,h,bz*r,material);
        point(b,bx*s,k,bz*s,material);
        point(b,ax*s,k,az*s,material);
    }

    private static int material(HaloWorks.Skin skin) {
        return switch (skin) {
            case FRAME -> 0x082c3744;
            case PLATE -> 0x08c6d2ca;
            case COPPER -> 0x08c6784c;
            case TEAL -> 0x08409385;
            case AMBER -> 0x09efaa2c;
            case WINDOW -> 0x0a22718b;
            case ICE -> 0x101f4656;
            case LIGHT -> LAMP;
            case RADIATOR -> 0x0b293c43;
            case WALKWAY -> 0x0a719197;
            case FABRICATION -> 0x0c98684a;
            case GARDEN -> 0x0c378d6d;
            case ARCHIVE -> 0x0c6a7090;
            case POWER -> 0x0c416b83;
        };
    }

    private static void ruin(BufferBuilder b,double x,double y,double z,int sector) {
        // Truncate each facet on the same break plane as the 3D blocks. The
        // axial well and the tower mouths remain open from above.
        for (int face=0;face<8;face++) {
            int j=(face+1)&7;
            double u=U[face],v=V[face],s=U[j],t=V[j];
            double a=x+53*u,c=z+53*v,d=x+53*s,e=z+53*t;
            double ha=y+HaloWorks.coreTop(sector,(int)(53*u),(int)(53*v))-6;
            double hb=y+HaloWorks.coreTop(sector,(int)(53*s),(int)(53*t))-6;
            point(b,a,y,c,STEEL); point(b,d,y,e,STEEL); point(b,d,hb,e,STEEL); point(b,a,ha,c,STEEL);
            point(b,a,ha,c,SHELL); point(b,d,hb,e,SHELL);
            point(b,x+10*s,hb,z+10*t,SHELL); point(b,x+10*u,ha,z+10*v,SHELL);
        }
        for(int sx=-1;sx<=1;sx+=2) for(int sz=-1;sz<=1;sz+=2) {
            int top=HaloWorks.towerTop(sector,sx,sz);
            octagon(b,x+sx*74,z+sz*74,6,18,y+1,y+top-3,0x043b6665);
            int bridge=Math.min(top,HaloWorks.coreTop(sector,37*sx,37*sz));
            for(int i=32;i<=Math.min(96,bridge);i+=32) {
                point(b,x+sx*34,y+i+1,z+sz*40,SHELL); point(b,x+sx*40,y+i+1,z+sz*34,SHELL);
                point(b,x+sx*70,y+i+1,z+sz*64,SHELL); point(b,x+sx*64,y+i+1,z+sz*70,SHELL);
            }
        }
    }

    private static void citadel(BufferBuilder b, double x, double y, double z) {
        octagon(b,x,z,0,23,y-76,y,STEEL);
        octagon(b,x,z,0,28,y,y+193,SHELL);
        octagon(b,x,z,0,42,y+193,y+205,CROWN);
        for (int side=-1;side<=1;side+=2) {
            // The twin masts have marker lights every ten blocks.
            for(int k=214;k<=244;k+=10) {
                box(b,x,z+side*13,2,2,y+k-9,y+k,PLATING);
                box(b,x,z+side*13,2,2,y+k,y+k+1,LAMP);
            }
            octagon(b,x+side*124,z,0,22,y,y+(side<0?81:113),STEEL);
            octagon(b,x,z+side*124,0,22,y,y+113,STEEL);
        }
        for (int axis=0;axis<2;axis++) for (int side=-1;side<=1;side+=2) {
            int dx=axis==0?side:0, dz=axis==1?side:0;
            int r=CitadelPier.BERTH;
            double base=y+CitadelPier.DECK, cx=x+dx*r, cz=z+dz*r;
            box(b,x+dx*204,z+dz*204,dx==0?7:28,dz==0?7:28,base-4,base+12,GALLERY);
            box(b,cx,cz,dx==0?CitadelPier.HALF:32,dz==0?CitadelPier.HALF:32,base-4,base+1,PAD);
            box(b,cx,cz,dx==0?4:32,dz==0?4:32,base-16,base-4,PLATING);
            for (int flank=-1;flank<=1;flank+=2) {
                // Model the existing crane supports and under-deck ribs, not just their lamps.
                box(b,cx+dz*flank*22,cz+dx*flank*22,dx==0?2:30,dz==0?2:30,base-10,base-4,PLATING);
                double a=cx+dz*flank*29,c=cz+dx*flank*29;
                box(b,a,c,dx==0?7:20,dz==0?7:20,base+25,base+26,TRIM);
                box(b,a,c,dx==0?7:20,dz==0?7:20,base+26,base+29,PLATING);
                for(int u=-20;u<=20;u+=10) {
                    double px=cx+dz*flank*34+dx*u,pz=cz+dx*flank*34+dz*u;
                    box(b,px,pz,2,2,base+1,base+28,PLATING);
                    box(b,px,pz,2,2,base+28,base+29,LAMP);
                }
            }
            box(b,x+dx*44,z+dz*44,dx==0?3:20,dz==0?3:20,y-49,y-12,STEEL);
        }
        for (int level=32;level<=64;level+=32) {
            box(b,x,z,176,7,y+level,y+level+12,GALLERY);
            box(b,x,z,7,176,y+level,y+level+12,GALLERY);
            int r = level==32 ? 68 : 138;
            octagon(b,x,z,r,r+18,y+level,y+level+13,GALLERY);
            int foot=level==32 ? 53 : 102;
            for(int dx=-1;dx<=1;dx+=2) for(int dz=-1;dz<=1;dz+=2)
                box(b,x+dx*foot,z+dz*foot,2,2,y+1,y+level,PLATING);
        }
    }

    private static final double[] U={1,.4,-.4,-1,-1,-.4,.4,1}, V={.4,1,1,.4,-.4,-1,-1,-.4};

    private static void octagon(BufferBuilder b,double x,double z,int inner,int outer,double lo,double hi,int color) {
        double[] u=U,v=V;
        for(int i=0;i<8;i++){
            int j=(i+1)&7;
            double a=x+outer*u[i], c=z+outer*v[i], d=x+outer*u[j], e=z+outer*v[j];
            point(b,a,lo,c,color); point(b,d,lo,e,color); point(b,d,hi,e,color); point(b,a,hi,c,color);
            if(inner!=0) {
                point(b,x+inner*u[i],lo,z+inner*v[i],color); point(b,x+inner*u[j],lo,z+inner*v[j],color);
                point(b,x+inner*u[j],hi,z+inner*v[j],color); point(b,x+inner*u[i],hi,z+inner*v[i],color);
            }
            for(int side=0;side<2;side++){
                double y=side==0?lo:hi;
                point(b,a,y,c,color); point(b,d,y,e,color);
                point(b,x+inner*u[j],y,z+inner*v[j],color); point(b,x+inner*u[i],y,z+inner*v[i],color);
            }
        }
    }

    private static void box(BufferBuilder b,double x,double z,int w,int d,double bottom,double top,int color) {
        cuboid(b,x-w,x+w,z-d,z+d,bottom,top,color);
    }

    private static void cuboid(BufferBuilder b,double x0,double x1,double z0,double z1,
                               double bottom,double top,int color) {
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
