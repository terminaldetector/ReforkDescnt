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
import net.minecraft.client.MinecraftClient;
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
    private static VertexBuffer mesh;
    private static boolean failed;
    private CubismStationView() {}

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(ctx -> ctx.register(
                Identifier.of("drmd", "cubism_station"), VertexFormats.POSITION_COLOR, shader -> {
                    program = shader;
                    failed = false;
                }));
        // DH and the measured horizon draw colour without writing the world depth buffer.
        // Submit after those passes, before regional clouds, to keep the dishes over the coast.
        WorldRenderEvents.AFTER_ENTITIES.register(CubismStationView::draw);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(CubismStationView::release));
    }

    private static void release() {
        if (mesh != null) mesh.close();
        mesh = null;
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
        float transition = Math.clamp(client.options.getClampedViewDistance() * 12f, 24f, 96f);
        try (var state = new LunarCelestialRenderer.DrawState()) {
            if (mesh == null) upload();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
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
            mesh.bind();
            mesh.draw(ctx.positionMatrix(), ctx.projectionMatrix(), program);
        } catch (RuntimeException | LinkageError error) {
            release();
            failed = true;
            DiagProblems.record("sky", "Coast station unavailable: " + error);
        }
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
