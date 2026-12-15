package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.TechCity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;

/** Meridian is static in Continuum coordinates. No chunk read or GL call on the worker. */
final class MeridianView {
    private static final Vec3d ORIGIN=new Vec3d(TechCity.CENTER_X,TechCity.DECK_Y,TechCity.CENTER_Z);
    private static ShaderProgram program;
    private static VertexBuffer mesh;
    private static CompletableFuture<MeridianMesh> pending;
    private static MeridianCoverage coverage;
    private static WeakReference<ClientWorld> lastWorld;
    private static int lastX,lastY,lastZ,lastRadius;
    private static long sampled;
    private static boolean complete,failed;

    private MeridianView(){}

    static void register(){
        CoreShaderRegistrationCallback.EVENT.register(ctx -> ctx.register(
                Identifier.of("drmd","meridian"), VertexFormats.POSITION_COLOR, shader -> {
                    program=shader;
                    failed=false;
                }));
        WorldRenderEvents.AFTER_ENTITIES.registerFirst(ctx -> {
            if (RegionalCloudRenderer.beforeClouds(ctx)) draw(ctx);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.registerFirst(ctx -> {
            if (!RegionalCloudRenderer.beforeClouds(ctx)) draw(ctx);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client) -> client.execute(MeridianView::release));
    }

    private static void release(){
        if(mesh!=null)mesh.close();
        mesh=null;
        pending=null;
        coverage=null;
        lastWorld=null;
        failed=false;
    }

    private static void draw(WorldRenderContext ctx){
        var world=ctx.world();
        var client=MinecraftClient.getInstance();
        if(world==null || world!=client.world || program==null || failed
                || !DescentConfig.hybridRender || !DescentConfig.cubismFarView || OffscreenWorldView.busy()
                || DescentClientState.lostEarth() || DescentClientState.isVoidEnding()
                || SkyContinuum.shaderPackActive() || Ps1SkyBackground.protectedView(ctx.camera(),false))return;
        var scale=PlanetScale.of(world);
        if(scale==null)return;
        var eye=ctx.camera().getPos();
        var local=eye.subtract(ORIGIN);
        if(local.lengthSquared()>131072.0*131072.0)return;
        var basis=ctx.positionMatrix();
        if(basis.m02()*local.x+basis.m12()*local.y+basis.m22()*local.z < -252)return;
        if(mesh==null && pending==null)pending=CompletableFuture.supplyAsync(MeridianMesh::build);
        if(pending!=null && !pending.isDone())return;
        try {
            if(mesh==null){
                try(var state=new LunarCelestialRenderer.DrawState()){upload();}
            }
            if(nativeReady(client,world,eye))return;
            try(var state=new LunarCelestialRenderer.DrawState()){
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LESS);
                RenderSystem.depthMask(true);
                RenderSystem.enableCull();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1,1,1,Ps1SkyBackground.skyExposure());
                program.getUniform("SectionRows").set(coverage.rows);
                program.getUniform("SectionBase").set((float)(MeridianCoverage.X*16-ORIGIN.x),
                        (float)(MeridianCoverage.Y*16-ORIGIN.y),(float)(MeridianCoverage.Z*16-ORIGIN.z));
                program.getUniform("LocalEye").set((float)local.x,(float)local.y,(float)local.z);
                program.getUniform("Globe").set((float)ORIGIN.x,(float)(ORIGIN.y-scale.earthCenterY()),
                        (float)ORIGIN.z,(float)scale.earthRadius());
                var moon=LunarCelestialRenderer.scaledMoon(world);
                if(moon==null)program.getUniform("Moon").set(0f,0f,0f,0f);
                else {
                    var centre=moon.getCenter().subtract(ORIGIN);
                    program.getUniform("Moon").set((float)centre.x,(float)centre.y,(float)centre.z,
                            (float)((moon.maxX-moon.minX)*.5));
                }
                var sky=RegionalCloudRenderer.ambient(world);
                program.getUniform("Air").set((float)sky.x,(float)sky.y,(float)sky.z,RegionalCloudRenderer.haze(world));
                double angle=world.getSkyAngle(ctx.tickCounter().getTickDelta(false))*Math.PI*2;
                program.getUniform("Sun").set((float)-Math.sin(angle),(float)Math.cos(angle),0f);
                mesh.bind();
                mesh.draw(ctx.positionMatrix(),ctx.projectionMatrix(),program);
            }
        }catch(RuntimeException | LinkageError error){
            release();
            failed=true;
            DiagProblems.record("sky","Meridian skyline unavailable: "+error);
        }
    }

    private static void upload(){
        var surface=pending.join();
        pending=null;
        coverage=surface.sections;
        var b=Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        surface.emit((x,y,z,c) -> b.vertex(x,y,z).color(c));
        mesh=new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.bind();
        mesh.upload(b.end());
    }

    private static boolean nativeReady(MinecraftClient client,ClientWorld world,Vec3d eye){
        int x=(int)Math.floor(eye.x/16),y=(int)Math.floor(eye.y/16),z=(int)Math.floor(eye.z/16);
        int radius=Math.max(2,client.options.getClampedViewDistance());
        long now=System.nanoTime();
        if(lastWorld==null || lastWorld.get()!=world)lastWorld=new WeakReference<>(world);
        else if(x==lastX && y==lastY && z==lastZ && radius==lastRadius && now-sampled<100_000_000L)
            return complete;
        var probe=new BlockPos.Mutable();
        complete=coverage.sample(x,y,z,radius,(sx,sy,sz)->
                LunarCelestialRenderer.sectionReady(client,world,sx,sy,sz,probe));
        sampled=now;
        lastX=x;lastY=y;lastZ=z;lastRadius=radius;
        return complete;
    }
}
