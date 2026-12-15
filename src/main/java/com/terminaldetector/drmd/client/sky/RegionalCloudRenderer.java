package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.cloud.RegionalCloudProfile;
import com.terminaldetector.drmd.client.cloud.RegionalCloudShader;
import com.terminaldetector.drmd.world.level.TechCity;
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
    private static boolean builtClouds, builtGlow;
    private static long built = Long.MIN_VALUE;
    private static long sampled = Long.MIN_VALUE;
    private static ClientWorld source;

    private RegionalCloudRenderer() {}

    public static void register() {
        RegionalCloudShader.register();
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
        if (client.player == null || !active(world) || DescentClientState.lostEarth() || DescentClientState.isVoidEnding()) {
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
                || Ps1SkyBackground.protectedView(ctx.camera(), false)) return;
        var scale = PlanetScale.of(world);
        var eye = ctx.camera().getPos();
        var relative = eye.subtract(0, scale.earthCenterY(), 0);
        double altitude = relative.length() - scale.earthRadius();
        if (altitude < -96) return;
        boolean show = DescentConfig.cloudPolicy.enabled()
                && MinecraftClient.getInstance().options.getCloudRenderModeValue() != CloudRenderMode.OFF;
        double sun = Math.cos(world.getSkyAngle(ctx.tickCounter().getTickDelta(false)) * Math.PI * 2);
        double glow = RegionalCloudProfile.glow(sun, eye.x, eye.y, eye.z);
        if (!show && glow <= 0 && local.rain() <= .05f) return;
        long tick = world.getTime();
        try (var state = new LunarCelestialRenderer.DrawState()) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1,1,1,1);
            if (show || glow > 0) {
                if (anchor == null || builtClouds != show || builtGlow != (glow > 0) || tick < built || tick - built >= (altitude > 1500 ? 6 : 2)
                        || eye.squaredDistanceTo(anchor) > 128 * 128) {
                    builtClouds = show;
                    builtGlow = glow > 0;
                    build(world, scale, tick, eye, relative, altitude);
                }
                if (clouds != null) {
                    var d = anchor.subtract(eye);
                    RegionalCloudShader.draw(clouds, anchor,
                            new Matrix4f(ctx.positionMatrix()).translate((float)d.x,(float)d.y,(float)d.z),
                            ctx.projectionMatrix(), glow);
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
        if (builtClouds) RegionalWeather.visibleFronts(VISIBLE, RegionalWeather.seed(world), tick, radius, surface, range);
        else VISIBLE.clear();
        VISIBLE.sort(Comparator.comparingDouble((StormFront s) -> s.centre().squaredDistanceTo(relative)).reversed());
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE_COLOR);
        double daylight = .17 + .83 * Math.max(0, Math.cos(world.getSkyAngle(0) * Math.PI * 2));
        boolean fancy = MinecraftClient.getInstance().options.getCloudRenderModeValue() == CloudRenderMode.FANCY;
        for (var front : VISIBLE) {
            double distance = front.centre().distanceTo(surface);
            double fade = Math.clamp((range-distance)/3100,0,1);
            double strength = front.strength()*fade;
            if (strength < .015) continue;
            double flash = front.flash(tick);
            if (distance < 11500 && strength > .22) {
                shower(out, front, relative, radius, strength, distance, daylight, flash, tick);
            }
            volume(out, front, relative, radius, 0, 0, 1, strength, daylight, flash, distance < 7000 ? 24 : 10);
            double reach = Math.min(9000, DescentConfig.cloudPolicy.range() * 2);
            if (!fancy || distance >= reach || altitude > 12000) continue;
            double detail = (1 - RegionalCloudProfile.ramp(reach * .60, reach, distance))
                    * (1 - RegionalCloudProfile.ramp(5000, 12000, altitude));
            // Stable detail travels with the front. No camera-based randomisation.
            for (int i=0; i<6; i++) {
                double angle = i*2.399963 + (front.id() & 255);
                double f = .28 + .093*i;
                volume(out, front, relative, radius, f*Math.cos(angle), f*Math.sin(angle),
                        .29 + .08*Math.sin(angle), .68*strength*detail, daylight, flash, 9);
            }
        }
        if (builtGlow) cityHaze(out, eye);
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
        double top = RegionalCloudProfile.top(front) + 36*along;
        var lower = centre.normalize().multiply(radius + base).subtract(eye);
        var upper = centre.subtract(front.heading().multiply(front.length() * width * RegionalCloudProfile.tail(front)))
                .normalize().multiply(radius + top).subtract(eye);
        double brightness = day * (front.electrical() ? .57 : .78);
        boolean above = upper.lengthSquared() < lower.lengthSquared();
        var near = above ? upper : lower;
        var far = above ? lower : upper;
        var previous = edge(front, centre, width, radius + (base+top)*.5, eye, 0);
        // Coordinates stay in the moving tangent frame through a roll or mesh rebuild.
        var tangentOrigin = eye.subtract(front.centre());
        for (int i=1; i<=steps; i++) {
            var next = edge(front, centre, width, radius + (base+top)*.5, eye, 2*Math.PI*i/steps);
            cloud(out, front, tangentOrigin, far, brightness * (above ? .64 : 1.26), above ? 1 : 0, flash, intensity*.51);
            cloud(out, front, tangentOrigin, previous, brightness, .3, flash, 0);
            cloud(out, front, tangentOrigin, next, brightness, .3, flash, 0);
            cloud(out, front, tangentOrigin, near, brightness * (above ? 1.26 : .64), above ? 0 : 1, flash, intensity*.93);
            cloud(out, front, tangentOrigin, next, brightness, .3, flash, 0);
            cloud(out, front, tangentOrigin, previous, brightness, .3, flash, 0);
            previous = next;
        }
    }

    private static void cloud(BufferBuilder out, StormFront front, Vec3d origin, Vec3d p,
                              double day, double underside, double flash, double alpha) {
        var tangent = origin.add(p);
        double u = tangent.dotProduct(front.heading()) / 154, v = tangent.dotProduct(front.across()) / 97;
        out.vertex((float)p.x, (float)p.y, (float)p.z)
                .texture((float)(64 + (front.id() & 31) + u), (float)v)
                .color((float)day, (float)underside, (float)flash, (float)alpha);
    }

    /** Glow stays in the air over the roofs even between storm systems. */
    private static void cityHaze(BufferBuilder out, Vec3d eye) {
        var c = new Vec3d(TechCity.CENTER_X, TechCity.DECK_Y + TechCity.HEIGHT + 54, TechCity.CENTER_Z).subtract(eye);
        double radius = TechCity.RADIUS * 3.6;
        var a = c.add(radius, -76, 0);
        for (int i = 1; i <= 24; i++) {
            double t = i * Math.PI / 12;
            var b = c.add(radius * Math.cos(t), -76, radius * Math.sin(t));
            haze(out, c, .37f);
            haze(out, a, 0);
            haze(out, b, 0);
            a = b;
        }
    }

    private static void haze(BufferBuilder out, Vec3d p, float alpha) {
        out.vertex((float)p.x,(float)p.y,(float)p.z).texture(-48,0).color(1f,1f,1f,alpha);
    }

    /** Wind-sheared curtains mark the wet core from the side. Reuse the front's
     * actual electrical pulse, so a visible flash and distant thunder share a clock. */
    private static void shower(BufferBuilder out, StormFront f, Vec3d eye, int radius, double strength,
                               double distance, double daylight, double flash, long tick) {
        var up = f.centre().normalize();
        double opacity = strength * f.moisture() * (1 - RegionalCloudProfile.ramp(6500,11500,distance));
        double glow = Math.min(1, daylight*.56 + flash*.38);
        for (int i = -4; i <= 4; i++) {
            var centre = f.centre().add(f.across().multiply(f.width() * i * .16));
            var top = centre.normalize().multiply(radius + RegionalWeather.BASE + 38).subtract(eye);
            var wind = f.heading().multiply(f.electrical() ? 72 : 38);
            var base = top.add(wind).subtract(up.multiply(195));
            var span = f.across().multiply(f.width() * .16);
            double a = opacity * (.27 - .04 * Math.abs(i));
            sheet(out, top, top.subtract(span), base, glow, a);
            sheet(out, top, base, top.add(span), glow, a);
        }
        if (flash < .15) return;
        long pulse = tick - f.pulseAge(tick);
        double angle = ((pulse ^ f.id()) & 255) * .024543693;
        var strike = f.centre().add(f.across().multiply(520*Math.cos(angle)))
                .add(f.heading().multiply(470*Math.sin(angle))).normalize();
        var previous = strike.multiply(radius + RegionalWeather.BASE + 35).subtract(eye);
        var side = strike.crossProduct(previous).normalize().multiply(Math.clamp(distance / 1200, .7, 6));
        for (int i=1; i<=11; i++) {
            var next = strike.multiply(radius + RegionalWeather.BASE + 35 - i*17).subtract(eye)
                    .add(f.heading().multiply(9*Math.sin(i*11 + angle)))
                    .add(f.across().multiply(13*Math.cos(i*17 - angle)));
            float alpha = (float)(flash * opacity);
            spark(out, previous, alpha); spark(out, next, alpha); spark(out, previous.add(side), alpha);
            spark(out, next, alpha); spark(out, next.add(side), alpha); spark(out, previous.add(side), alpha);
            previous = next;
        }
    }

    private static void sheet(BufferBuilder out, Vec3d a, Vec3d b, Vec3d c, double glow, double alpha) {
        curtain(out,a,glow,alpha); curtain(out,b,glow,0); curtain(out,c,glow,0);
    }

    private static void curtain(BufferBuilder out, Vec3d p, double glow, double alpha) {
        out.vertex((float)p.x,(float)p.y,(float)p.z).texture(-80,0)
                .color((float)glow*.75f,(float)glow*.82f,(float)glow,(float)alpha);
    }

    private static void spark(BufferBuilder out, Vec3d p, float alpha) {
        out.vertex((float)p.x,(float)p.y,(float)p.z).texture(-80,0).color(.78f,.88f,1f,alpha);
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
