package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.level.CoastStation;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** A single station LOD positioned by the current server. The native terrain depth stays authoritative. */
final class CubismStationView {
    private static ShaderProgram program;
    private static VertexBuffer mesh, blocks;
    private static CompletableFuture<CubismStationVoxels> pending;
    private static CubismStationCoverage coverage;
    private static java.lang.ref.WeakReference<ClientWorld> lastWorld;
    private static BlockPos lastAnchor;
    private static long sampledAt;
    private static int lastX,lastY,lastZ,lastRadius;
    // Alpha 1 selects unlit lamps. All other materials take directional light.
    private static final int[] PALETTE = {0,0xff888d91,0xffe9e4dc,0xff244544,0xff363742,
            0xffbec4c9,0xffdf6c25,0xffa96544,0xffe2b43f,0xff398291,0x019dfbf5,
            0x01ffb552,0xffc7c9c9,0xff979a95,0xff2b2c35};
    private static boolean failed;
    private CubismStationView() {}

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(ctx -> ctx.register(
                Identifier.of("drmd", "cubism_station"), VertexFormats.POSITION_COLOR, shader -> {
                    program = shader;
                    failed = false;
                }));
        // DH's double-pass fade reads vanilla depth at the end of tripwire.
        // Earlier station depth would be mistaken for far vanilla terrain and
        // replaced by fog. Keep self-occlusion, then let lights and cockpit draw.
        WorldRenderEvents.AFTER_ENTITIES.registerFirst(ctx -> {
            if (RegionalCloudRenderer.beforeClouds(ctx)) draw(ctx);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.registerFirst(ctx -> {
            if (!RegionalCloudRenderer.beforeClouds(ctx)) draw(ctx);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(CubismStationView::release));
    }

    private static void release() {
        if (mesh != null) mesh.close();
        if (blocks != null) blocks.close();
        mesh = blocks = null;
        // No world reference escapes to the background build.
        lastWorld = null;
        lastAnchor = null;
        coverage = null;
        failed = false;
    }

    private static void draw(WorldRenderContext ctx) {
        var world = ctx.world();
        var anchor = PlanetClientState.INSTANCE.coastStation();
        var client = MinecraftClient.getInstance();
        if (anchor == null || world == null || world != client.world || program == null || failed
                || !DescentConfig.hybridRender || !DescentConfig.cubismFarView || OffscreenWorldView.busy()
                || DescentClientState.lostEarth() || DescentClientState.isVoidEnding()
                || SkyContinuum.shaderPackActive() || Ps1SkyBackground.protectedView(ctx.camera(),false)) return;
        var eye = ctx.camera().getPos();
        var origin = Vec3d.ofCenter(anchor);
        var local = eye.subtract(origin);
        // Behind the camera or smaller than one pixel at normal field of view.
        if (local.lengthSquared() > 524288.0 * 524288.0) return;
        var basis = ctx.positionMatrix();
        if (basis.m02()*local.x + basis.m12()*local.y + basis.m22()*local.z < -190) return;
        var scale = PlanetScale.of(world);
        var moon = LunarCelestialRenderer.scaledMoon(world);
        int radius = Math.max(2,client.options.getClampedViewDistance());
        // Build before the first native section could enter view. The far mesh remains
        // opaque until the detailed mesh is ready, including first spawn at the pier.
        double distance = local.length();
        int cutoff = Math.max(448,radius*16+208);
        try (var state = new LunarCelestialRenderer.DrawState()) {
            if (distance < cutoff+512 && blocks == null) prepare();
            boolean detailed = blocks != null && distance < cutoff;
            if (!detailed && mesh == null) upload();
            if (detailed || distance < cutoff) {
                updateCoverage(client, world, anchor, eye, radius);
                program.getUniform("SectionBase").set((float)(coverage.x0*16-origin.x),
                        (float)(coverage.y0*16-origin.y),(float)(coverage.z0*16-origin.z),detailed?1f:-1f);
                program.getUniform("SectionRows").set(coverage.rows);
            } else program.getUniform("SectionBase").set(0f,0f,0f,0f);
            float transition=radius*15f;
            float fog=RenderSystem.getShaderFogStart();
            if (fog>8 && Float.isFinite(fog)) transition=Math.min(transition,fog);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            // Real block depth rejects the proxy. Let the dish itself reject its
            // own rear spars and the pier behind it, then restore the caller's mask.
            RenderSystem.depthMask(true);
            if(detailed)RenderSystem.enableCull();else RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1,1,1,Ps1SkyBackground.skyExposure());
            double sun = world.getSkyAngle(ctx.tickCounter().getTickDelta(false)) * Math.PI * 2;
            program.getUniform("Sun").set((float)-Math.sin(sun),(float)Math.cos(sun),0f,transition);
            program.getUniform("LocalEye").set((float)local.x,(float)local.y,(float)local.z);
            if (scale == null) program.getUniform("Globe").set(0f,0f,0f,0f);
            else program.getUniform("Globe").set((float)origin.x, (float)(origin.y-scale.earthCenterY()),
                    (float)origin.z,(float)scale.earthRadius());
            if (moon == null) program.getUniform("Moon").set(0f,0f,0f,0f);
            else {
                var centre = moon.getCenter().subtract(origin);
                program.getUniform("Moon").set((float)centre.x,(float)centre.y,(float)centre.z,
                        (float)((moon.maxX-moon.minX) * .5));
            }
            VertexBuffer display=detailed ? blocks : mesh;
            display.bind();
            display.draw(ctx.positionMatrix(), ctx.projectionMatrix(), program);
        } catch (RuntimeException | LinkageError error) {
            release();
            failed = true;
            DiagProblems.record("sky", "Coast station unavailable: " + error);
        }
    }

    private static void updateCoverage(MinecraftClient client,ClientWorld world,BlockPos anchor,Vec3d eye,int radius){
        int ex=(int)Math.floor(eye.x/16),ey=(int)Math.floor(eye.y/16),ez=(int)Math.floor(eye.z/16);
        long now=System.nanoTime();
        if (lastWorld==null || world!=lastWorld.get() || !anchor.equals(lastAnchor)) {
            lastWorld=new java.lang.ref.WeakReference<>(world);
            lastAnchor=anchor.toImmutable();
            coverage=new CubismStationCoverage(anchor.getX(),anchor.getY(),anchor.getZ());
        } else if(ex==lastX && ey==lastY && ez==lastZ && radius==lastRadius && now-sampledAt<50_000_000L)return;
        int dx=CoastStation.CENTER.getX()-anchor.getX(),dy=CoastStation.CENTER.getY()-anchor.getY();
        int dz=CoastStation.CENTER.getZ()-anchor.getZ();
        var probe=new BlockPos.Mutable();
        coverage.sample(ex,ey,ez,radius,(x,y,z) -> CoastStation.intersects(x*16+dx,y*16+dy,z*16+dz)
                && LunarCelestialRenderer.sectionReady(client,world,x,y,z,probe));
        sampledAt=now;
        lastX=ex;lastY=ey;lastZ=ez;lastRadius=radius;
    }

    private static void prepare() {
        if(pending==null)pending=CompletableFuture.supplyAsync(() -> CubismStationVoxels.build(CubismStationView::material));
        if(!pending.isDone())return;
        var task=pending;
        pending=null;
        var surface=task.join();
        var b=Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS,VertexFormats.POSITION_COLOR);
        surface.emit((x,y,z,c) -> b.vertex(x,y,z).color(c),PALETTE);
        blocks=new VertexBuffer(VertexBuffer.Usage.STATIC);
        blocks.bind();
        blocks.upload(b.end());
    }

    private static byte material(int x,int y,int z) {
        var state=CoastStation.local(x,y,z);
        if(state==null)return 0;
        var b=state.getBlock();
        if(b==Blocks.SMOOTH_QUARTZ || b==ModWorldBlocks.LOCATOR_PANEL)return 2;
        if(b==Blocks.DARK_PRISMARINE)return 3;
        if(b==Blocks.DEEPSLATE_BRICKS || b==Blocks.DEEPSLATE_TILES)return 4;
        if(b==Blocks.IRON_BLOCK)return 5;
        if(b==Blocks.ORANGE_CONCRETE)return 6;
        if(b==Blocks.WAXED_CUT_COPPER)return 7;
        if(b==Blocks.YELLOW_CONCRETE)return 8;
        if(b==Blocks.CYAN_STAINED_GLASS)return 9;
        if(b==Blocks.SEA_LANTERN || b==ModWorldBlocks.LOCATOR_RESONATOR)return 10;
        if(b==Blocks.SHROOMLIGHT || b==ModWorldBlocks.LOCATOR_CORE)return 11;
        if(b==Blocks.SMOOTH_STONE)return 12;
        if(b==Blocks.LIGHT_GRAY_CONCRETE)return 13;
        if(b==Blocks.POLISHED_BLACKSTONE_BRICKS)return 14;
        return 1;
    }

    private static void upload() {
        var dishes = new CubismStationMesh.Dish[CoastStation.WINGS];
        for (int i=0;i<dishes.length;i++) {
            var p = CoastStation.dish(i).subtract(CoastStation.CENTER);
            var n = CoastStation.normal(i);
            dishes[i] = new CubismStationMesh.Dish(p.getX(),p.getY(),p.getZ(),n.x,n.y,n.z);
        }
        var b = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        CubismStationMesh.emit((x,y,z,c) -> b.vertex(x,y,z).color(c), dishes,
                CoastStation.RADIUS, CoastStation.FOCUS, CoastStation::sag);
        mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.bind();
        mesh.upload(b.end());
    }
}
