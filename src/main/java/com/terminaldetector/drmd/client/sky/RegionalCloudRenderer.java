package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import com.terminaldetector.drmd.world.atmosphere.StormFront;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.render.*;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;

/** One sky-depth batch of closed cloud volumes and a small local rain batch.
 * No cloud entities, terrain generation or screen-sized auxiliary buffers. */
public final class RegionalCloudRenderer {
    private static final ArrayList<StormFront> VISIBLE = new ArrayList<>();
    private static RegionalWeather.Sample local = RegionalWeather.CLEAR;
    private static VertexBuffer clouds, rainBuffer;
    private static Vec3d anchor;
    private static long built = Long.MIN_VALUE;
    private static long sampled = Long.MIN_VALUE;
    private static ClientWorld source;

    private RegionalCloudRenderer() {}

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(RegionalCloudRenderer::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        WorldRenderEvents.AFTER_ENTITIES.register(RegionalCloudRenderer::draw);
    }

    private static void release() {
        if (clouds != null) clouds.close();
        clouds = null;
        if (rainBuffer != null) rainBuffer.close();
        rainBuffer = null;
        anchor = null;
        VISIBLE.clear();
        local = RegionalWeather.CLEAR;
        built = sampled = Long.MIN_VALUE;
        source = null;
    }

    public static boolean active(ClientWorld world) {
        return PlanetScale.of(world) != null && SkyContinuum.active(world)
                && !OffscreenWorldView.busy() && !SkyContinuum.shaderPackActive();
    }

    static RegionalWeather.Sample local(ClientWorld world) {
        return world == source && !OffscreenWorldView.busy() ? local : RegionalWeather.CLEAR;
    }

    private static void tick(MinecraftClient client) {
        var world = client.world;
        if (world != source) release();
        if (client.player == null || !active(world)) {
            local = RegionalWeather.CLEAR;
            return;
        }
        source = world;
        long tick = world.getTime();
        if (tick == sampled || client.isPaused()) return;
        sampled = tick;
        var eye = client.gameRenderer.getCamera().getPos();
        local = RegionalWeather.sample(world, eye);
        // Vanilla's global values would otherwise make the Moon darken in an Earth shower.
        world.setRainGradient(local.rain());
        world.setThunderGradient(local.thunder());
        if (local.rain() > .05f && tick % 9 == 0) {
            world.playSound(eye.x, eye.y, eye.z, SoundEvents.WEATHER_RAIN, SoundCategory.WEATHER,
                    .18f * local.rain(), .86f, false);
        }
        if (local.thunder() > .16f && local.front().pulseAge(tick) == 9) {
            world.playSound(eye.x, eye.y, eye.z, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER,
                    SoundCategory.WEATHER, .72f * local.thunder(), .88f, false);
        }
    }

    private static void draw(WorldRenderContext ctx) {
        var world = ctx.world();
        if (!active(world) || source != world || DescentClientState.lostEarth() || DescentClientState.isVoidEnding()
                || SkyEnvelopeShader.program() == null || Ps1SkyBackground.protectedView(ctx.camera(), false)) return;
        var scale = PlanetScale.of(world);
        var eye = ctx.camera().getPos();
        var relative = eye.subtract(0, scale.earthCenterY(), 0);
        double altitude = relative.length() - scale.earthRadius();
        if (altitude < -96) return;
        boolean show = DescentConfig.cloudPolicy.enabled()
                && MinecraftClient.getInstance().options.getCloudRenderModeValue() != CloudRenderMode.OFF;
        if (!show && local.rain() <= .05f) return;
        long tick = world.getTime();
        try (var state = new LunarCelestialRenderer.DrawState()) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1,1,1,1);
            if (show) {
                if (anchor == null || tick < built || tick - built >= (altitude > 1500 ? 6 : 2)
                        || eye.squaredDistanceTo(anchor) > 128 * 128) {
                    build(world, scale, tick, eye, relative, altitude);
                }
                if (clouds != null) {
                    var d = anchor.subtract(eye);
                    clouds.bind();
                    clouds.draw(new Matrix4f(ctx.positionMatrix()).translate((float)d.x,(float)d.y,(float)d.z),
                            ctx.projectionMatrix(), SkyEnvelopeShader.program());
                }
            }
            if (local.rain() > .05f && altitude < RegionalWeather.TOP) {
                rain(ctx, relative.normalize(), tick, ctx.tickCounter().getTickDelta(false));
            }
        }
    }

    private static void build(ClientWorld world, PlanetScale scale, long tick, Vec3d eye, Vec3d relative, double altitude) {
        built = tick;
        anchor = eye;
        int radius = scale.earthRadius();
        var surface = relative.normalize().multiply(radius);
        // Limit CPU work at orbit, and cull cells behind the horizon before tessellation.
        double horizon = Math.sqrt(Math.max(0, altitude * (2*radius + altitude)))
                + Math.sqrt(RegionalWeather.TOP * (2.0*radius + RegionalWeather.TOP));
        double range = Math.min(40_000, horizon + 3100);
        RegionalWeather.visibleFronts(VISIBLE, RegionalWeather.seed(world), tick, radius, surface, range);
        VISIBLE.sort(Comparator.comparingDouble((StormFront s) -> s.centre().squaredDistanceTo(relative)).reversed());
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        double daylight = .17 + .83 * Math.max(0, Math.cos(world.getSkyAngle(0) * Math.PI * 2));
        for (var front : VISIBLE) {
            double distance = front.centre().distanceTo(surface);
            double fade = Math.clamp((range-distance)/3100,0,1);
            double strength = front.strength()*fade;
            if (strength < .015) continue;
            double flash = front.flash(tick);
            volume(out, front, relative, radius, 0, 0, 1, strength, daylight, flash, distance < 7000 ? 24 : 9);
            if (distance > 9000) continue;
            double detail = Math.clamp((9000-distance)/4500,0,1);
            // Stable detail travels with the front. No camera-based randomisation.
            for (int i=0; i<10; i++) {
                double angle = i*2.399963 + (front.id() & 255);
                double f = .22 + .056*i;
                volume(out, front, relative, radius, f*Math.cos(angle), f*Math.sin(angle),
                        .29 + .08*Math.sin(angle), .68*strength*detail, daylight, flash, 9);
            }
        }
        var mesh = out.endNullable();
        if (mesh == null) {
            if (clouds != null) clouds.close();
            clouds = null;
            return;
        }
        if (clouds == null) clouds = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        clouds.bind();
        clouds.upload(mesh);
    }

    private static void volume(BufferBuilder out, StormFront front, Vec3d eye, int radius,
                               double along, double across, double width, double intensity,
                               double day, double flash, int steps) {
        var centre = front.centre().add(front.heading().multiply(front.length()*along))
                .add(front.across().multiply(front.width()*across));
        double base = RegionalWeather.BASE + 28*across;
        double top = RegionalWeather.TOP - (front.electrical() ? 0 : 95) + 46*along;
        var lower = centre.normalize().multiply(radius + base).subtract(eye);
        var upper = centre.normalize().multiply(radius + top).subtract(eye);
        double brightness = day * (front.electrical() ? .48 : .73) + flash;
        boolean above = upper.lengthSquared() < lower.lengthSquared();
        var near = above ? upper : lower;
        var far = above ? lower : upper;
        var previous = edge(front, centre, width, radius + (base+top)*.5, eye, 0);
        for (int i=1; i<=steps; i++) {
            var next = edge(front, centre, width, radius + (base+top)*.5, eye, 2*Math.PI*i/steps);
            vertex(out, far, brightness * (above ? .57 : 1.24), intensity*.44);
            vertex(out, previous, brightness, 0);
            vertex(out, next, brightness, 0);
            vertex(out, near, brightness * (above ? 1.24 : .57), intensity*.91);
            vertex(out, next, brightness, 0);
            vertex(out, previous, brightness, 0);
            previous = next;
        }
    }

    private static Vec3d edge(StormFront front, Vec3d centre, double width, double radius, Vec3d eye, double angle) {
        double f = width * (.98 + .08*Math.cos(5*angle + (front.id() & 63)));
        return centre.add(front.heading().multiply(front.length() * f * Math.cos(angle)))
                .add(front.across().multiply(front.width() * f * Math.sin(angle)))
                .normalize().multiply(radius).subtract(eye);
    }

    private static void vertex(BufferBuilder out, Vec3d p, double brightness, double alpha) {
        float c = (float)Math.clamp(brightness, 0, 1);
        out.vertex((float)p.x, (float)p.y, (float)p.z).color(c*.92f,c*.96f,c,(float)alpha);
    }

    private static void rain(WorldRenderContext ctx, Vec3d up, long tick, float partial) {
        Vec3d x = (Math.abs(up.y) < .9 ? new Vec3d(0,1,0) : new Vec3d(0,0,1)).crossProduct(up).normalize();
        Vec3d z = up.crossProduct(x);
        var fall = local.wind().multiply(.026).subtract(up.multiply(.94));
        var eye = ctx.camera().getPos();
        double ax = x.dotProduct(eye), az = z.dotProduct(eye);
        double time = (tick % 20 + partial) * .8 + up.dotProduct(eye);
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        int count = (int)(112 * local.rain());
        var width = x.multiply(.022);
        for (int i=0; i<count; i++) {
            double dx = wrap(i * 3.83 - ax), dz = wrap(i * 7.79 - az);
            double y = wrap(i * 5.29 - time);
            var top = x.multiply(dx).add(z.multiply(dz)).add(up.multiply(y));
            var bottom = top.add(fall);
            vertex(out, top, .9, .05);
            vertex(out, top.add(width), .9, .05);
            vertex(out, bottom.add(width), .9, .48);
            vertex(out, bottom, .9, .48);
        }
        var mesh = out.endNullable();
        if (mesh == null) return;
        var shader = GameRenderer.getPositionColorProgram();
        if (shader == null) { mesh.close(); return; }
        if (rainBuffer == null) rainBuffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        rainBuffer.bind();
        rainBuffer.upload(mesh);
        rainBuffer.draw(ctx.positionMatrix(), ctx.projectionMatrix(), shader);
    }

    private static double wrap(double x) { return x - 16 * Math.floor((x+8) / 16); }
}
