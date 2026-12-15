package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.cloud.RegionalCloudProfile;
import com.terminaldetector.drmd.client.cloud.RegionalCloudShader;
import com.terminaldetector.drmd.world.level.TechCity;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import com.terminaldetector.drmd.world.atmosphere.PlanetCirculation;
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
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;

/** One depth-clipped batch of closed cloud volumes and a small local rain batch.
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
    private static Vec3d ambient = Vec3d.ZERO;
    private static float haze, snow;
    private static boolean early, painted, announced;

    public static float haze(World world) {
        return world == source && !OffscreenWorldView.busy() ? haze : 0;
    }

    public static Vec3d ambient(World world) {
        return world == source && !OffscreenWorldView.busy() ? ambient : Vec3d.ZERO;
    }

    private RegionalCloudRenderer() {}

    public static void register() {
        RegionalCloudShader.register();
        WorldRenderEvents.START.register(ctx -> {
            if (!OffscreenWorldView.busy()) painted = false;
        });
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
        announced = false;
        source = null;
        haze = snow = 0;
        ambient = Vec3d.ZERO;
        painted = false;
        early = true;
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
            haze = snow = 0;
            ambient = Vec3d.ZERO;
            return;
        }
        source = world;
        long tick = world.getTime();
        if (tick == sampled || client.isPaused()) return;
        sampled = tick;
        var eye = client.gameRenderer.getCamera().getPos();
        local = RegionalWeather.sample(world, eye);
        var scale = PlanetScale.of(world);
        var relative = eye.subtract(0, scale.earthCenterY(), 0);
        var up = relative.normalize();
        double angle = world.getSkyAngle(0)*Math.PI*2;
        haze = RegionalCloudProfile.haze(relative.length() - scale.earthRadius(), local);
        ambient = RegionalCloudProfile.ambient(up.y*Math.cos(angle)-up.x*Math.sin(angle), local);
        snow = RegionalWeather.snowFraction(relative, scale.earthRadius(), tick);
        // Vanilla's global values would otherwise make the Moon darken in an Earth shower.
        world.setRainGradient(local.rain());
        world.setThunderGradient(local.thunder());
        if (local.rain() * (1 - snow) > .05f && tick % 9 == 0) {
            world.playSound(eye.x, eye.y, eye.z, SoundEvents.WEATHER_RAIN, SoundCategory.WEATHER,
                    .18f * local.rain() * (1 - snow), .86f, false);
        }
        if (local.thunder() > .16f && local.front().pulseAge(tick) == 9) {
            world.playSound(eye.x, eye.y, eye.z, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER,
                    SoundCategory.WEATHER, .72f * local.thunder(), .88f, false);
        }
    }

    /** Draw behind DH on drivers lacking a verifiable depth texture, never over its terrain. */
    public static void sky(Matrix4f view, Matrix4f projection, float delta, Camera camera, boolean foggy) {
        var client = MinecraftClient.getInstance();
        if (!early || painted || OptiFineBridge.shadowPass() || !active(client.world) || client.world != source
                || Ps1SkyBackground.protectedView(camera, foggy)
                || DescentClientState.lostEarth() || DescentClientState.isVoidEnding()
                || !com.terminaldetector.drmd.world.compat.DistantHorizonsCompat.isPresent()) return;
        render(client.world, camera.getPos(), view, projection, delta, true);
        painted = true;
    }

    // Above the tallest landmark the two meshes have to participate in the
    // atmospheric depth test. Near the ground they still need the late pass
    // after DH's double fade. Never defer weather past DH's terrain depth.
    static boolean beforeClouds(WorldRenderContext ctx) {
        if (!active(ctx.world()) || !DescentConfig.cloudPolicy.enabled()
                || MinecraftClient.getInstance().options.getCloudRenderMode().getValue() == CloudRenderMode.OFF)
            return false;
        var eye = ctx.camera().getPos();
        return -PlanetScale.of(ctx.world()).depth(eye.x, eye.y, eye.z) > RegionalWeather.BASE + 24;
    }

    private static void draw(WorldRenderContext ctx) {
        var world = ctx.world();
        if (!active(world) || source != world || DescentClientState.lostEarth() || DescentClientState.isVoidEnding()
                || Ps1SkyBackground.protectedView(ctx.camera(), false)) return;
        early = RegionalCloudShader.needsEarlyPass(MinecraftClient.getInstance());
        var eye = ctx.camera().getPos();
        float delta = ctx.tickCounter().getTickDelta(false);
        if (!painted && !early) render(world, eye, ctx.positionMatrix(), ctx.projectionMatrix(), delta, false);
        if (local.rain() > .05f) {
            try (var state = new LunarCelestialRenderer.DrawState()) {
                setup();
                rain(ctx, eye.subtract(0, PlanetScale.of(world).earthCenterY(), 0).normalize(), world.getTime(), delta);
            }
        }
    }

    private static void setup() {
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1,1,1,1);
    }

    private static void render(ClientWorld world, Vec3d eye, Matrix4f view, Matrix4f projection, float delta, boolean sky) {
        var scale = PlanetScale.of(world);
        var relative = eye.subtract(0, scale.earthCenterY(), 0);
        double altitude = relative.length() - scale.earthRadius();
        if (altitude < -96) return;
        // The vanilla derived mode is forcibly OFF below four chunks. This
        // mesh is independent of resident columns. Honour the user's option.
        boolean show = DescentConfig.cloudPolicy.enabled()
                && MinecraftClient.getInstance().options.getCloudRenderMode().getValue() != CloudRenderMode.OFF;
        double sun = Math.cos(world.getSkyAngle(delta) * Math.PI * 2);
        double glow = RegionalCloudProfile.glow(sun, eye.x, eye.y, eye.z);
        if (!show && glow <= 0) return;
        long tick = world.getTime();
        try (var state = new LunarCelestialRenderer.DrawState()) {
            setup();
            if (anchor == null || builtClouds != show || builtGlow != (glow > 0) || tick < built || tick - built >= (altitude > 1500 ? 6 : 2)
                    || eye.squaredDistanceTo(anchor) > 128 * 128) {
                builtClouds = show;
                builtGlow = glow > 0;
                build(world, scale, tick, eye, relative, altitude);
            }
            if (clouds != null) {
                var d = anchor.subtract(eye);
                RegionalCloudShader.draw(clouds, anchor, eye, scale.earthCenterY(),
                        new Matrix4f(view).translate((float)d.x,(float)d.y,(float)d.z),
                        projection, glow, sky);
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
        double range = Math.min(40_000, horizon + 4900);
        if (builtClouds) RegionalWeather.visibleFronts(VISIBLE, RegionalWeather.seed(world), tick, radius, surface, range);
        else VISIBLE.clear();
        VISIBLE.sort(Comparator.comparingDouble((StormFront s) -> s.centre().squaredDistanceTo(relative)).reversed());
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE_COLOR);
        boolean fancy = MinecraftClient.getInstance().options.getClampedViewDistance() >= 4
                && MinecraftClient.getInstance().options.getCloudRenderMode().getValue() == CloudRenderMode.FANCY;
        double angleSun = world.getSkyAngle(0) * Math.PI * 2;
        var sun = new Vec3d(-Math.sin(angleSun), Math.cos(angleSun), 0);
        if (builtClouds && !announced) {
            com.terminaldetector.drmd.DescentMod.LOGGER.info(
                    "Planet weather active on {} with {} visible fronts, upper layer Y+{}, detail={}",
                    scale.id(), VISIBLE.size(), RegionalWeather.TOP + 84, fancy ? "full" : "light");
            announced = true;
        }
        if (builtClouds) veil(out, relative, radius, altitude, sun, tick, fancy, RegionalWeather.seed(world));
        for (var front : VISIBLE) {
            double incidence = front.centre().dotProduct(sun) / radius;
            double daylight = .14 + .86 * RegionalCloudProfile.ramp(-.16,.58,incidence);
            double distance = front.centre().distanceTo(surface);
            double fade = Math.clamp((range-distance)/4900,0,1);
            double strength = front.strength()*fade;
            if (strength < .015) continue;
            double flash = front.flash(tick);
            if (distance < 11500 && strength > .22) {
                shower(out, front, relative, radius, fade, distance, daylight, flash, tick);
            }
            volume(out, front, relative, radius, 0, 0, 1, strength, daylight, sun, flash);
            double reach = Math.min(9000, DescentConfig.cloudPolicy.range() * 2);
            if (front.stratiform() || !fancy || distance >= reach || altitude > 12000) continue;
            double detail = (1 - RegionalCloudProfile.ramp(reach * .60, reach, distance))
                    * (1 - RegionalCloudProfile.ramp(5000, 12000, altitude));
            // Stable detail travels with the front. No camera-based randomisation.
            for (int i=0; i<6; i++) {
                double angle = i*2.399963 + (front.id() & 255);
                double f = .28 + .093*i;
                volume(out, front, relative, radius, f*Math.cos(angle), f*Math.sin(angle),
                        .29 + .08*Math.sin(angle), .68*strength*detail, daylight, sun, flash);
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

    private record Air(Vec3d at, double u, double v, double light, double dusk, double cloud, double haze) {}

    /** One adaptive spherical cap. Positions are radial, drift and cloud streets live in
     * planet coordinates, so neither camera rotation nor changing view distance spins the sky. */
    private static void veil(BufferBuilder out, Vec3d eye, int radius, double altitude, Vec3d sun,
                             long tick, boolean fancy, long seed) {
        double height = RegionalWeather.TOP + 84;
        double clearance = Math.abs(height - altitude);
        double blend = RegionalCloudProfile.ramp(4, 78, clearance);
        if (blend <= 0) return;
        double cap = RegionalCloudProfile.cap(radius, altitude, height);
        var up = eye.normalize();
        var east = (Math.abs(up.y) > .92 ? new Vec3d(0,0,1) : new Vec3d(0,1,0)).crossProduct(up).normalize();
        var north = up.crossProduct(east);
        int sides = fancy ? 40 : 24;
        int rows = fancy ? 15 : 10;
        Air[] last = new Air[sides], row = new Air[sides];
        double drift = Math.floorMod(tick, 2400000L) * (Math.PI * 2 / 2400000);
        double phase = drift + (seed & 8191) * .000767;
        double c = Math.cos(phase), s = Math.sin(phase);
        double orbital = RegionalCloudProfile.ramp(1900, 21000, altitude);
        for (int j=0; j<=rows; j++) {
            double t = (double)j/rows;
            double angle = cap * (orbital*t + (1-orbital)*t*t*t);
            double a = Math.sin(angle), b = Math.cos(angle);
            for (int i=0; i<sides; i++) {
                double arc = i * (Math.PI*2/sides);
                var n = up.multiply(b).add(east.multiply(a*Math.cos(arc))).add(north.multiply(a*Math.sin(arc)));
                double x = n.x*c + n.z*s, y = n.y, z = n.z*c - n.x*s;
                double sunDot = n.dotProduct(sun);
                double day = RegionalCloudProfile.ramp(-.13,.42,sunDot);
                double dusk = 1 - RegionalCloudProfile.ramp(.01,.24,Math.abs(sunDot));
                double band = Math.sin(31*z + 15*y + 3*Math.sin(x*8 + y*6));
                double wave = Math.cos(47*x + 26*y + band*2);
                double humidity = StormFront.moistureAt(y, tick);
                double lift = PlanetCirculation.lift(seed,tick,n.x*radius,n.y*radius,n.z*radius);
                double coverage = (.38 + .18*band + .12*wave + .30*lift)*(.53 + .47*humidity);
                var at = n.multiply(radius + height + 35*coverage).subtract(eye);
                double grazing = 1 - Math.min(1, Math.abs(n.dotProduct(at))/Math.max(1,at.length()));
                double taper = blend * (1 - RegionalCloudProfile.ramp(.91,1,t));
                double scatter = (.018 + .37*grazing*grazing + haze*.09) * taper;
                double span = radius / 360.;
                row[i] = new Air(at, (x + .39*y + .12*z)*span, (z - .62*y)*span,
                        day, dusk, coverage*taper, scatter);
            }
            if (j > 0) for (int i=0; i<sides; i++) {
                int next = (i + 1) % sides;
                if (j > 1) { air(out,last[i]); air(out,last[next]); air(out,row[i]); }
                air(out,row[i]); air(out,last[next]); air(out,row[next]);
            }
            Air[] swap = row; row = last; last = swap;
        }
    }

    private static void air(BufferBuilder out, Air a) {
        out.vertex((float)a.at.x, (float)a.at.y, (float)a.at.z)
                .texture((float)(-4096+a.u), (float)a.v)
                .color((float)a.light, (float)a.dusk, (float)a.cloud, (float)a.haze);
    }

    // Winding is outward. The exit faces alone cover the entire visible interval,
    // even if the pilot flies through the front. One batch with the upper veil.
    private static final int[] BOX = {
            4,5,7, 4,7,6,  0,2,3, 0,3,1,
            1,3,7, 1,7,5,  0,4,6, 0,6,2,
            2,6,7, 2,7,3,  0,1,5, 0,5,4
    };

    private static void volume(BufferBuilder out, StormFront front, Vec3d eye, int radius,
                               double along, double across, double width, double intensity,
                               double day, Vec3d sun, double flash) {
        if (intensity < .004) return;
        double base = RegionalWeather.BASE + 28*across + (front.stratiform() ? 94 : 0);
        double top = RegionalCloudProfile.top(front) + 36*along + (front.stratiform() ? 88 : 0);
        double shift = along - .5 * width * RegionalCloudProfile.tail(front);
        var up = front.centre().add(front.heading().multiply(front.length()*shift))
                .add(front.across().multiply(front.width()*across)).normalize();
        var centre = up.multiply(radius + (top + base) * .5).subtract(eye);
        var pole = Math.abs(up.y) > .92 ? new Vec3d(0,0,1) : new Vec3d(0,1,0);
        var east = pole.crossProduct(up).normalize();
        double yaw = Math.atan2(front.heading().dotProduct(up.crossProduct(east)), front.heading().dotProduct(east));
        double facing = front.heading().dotProduct(sun)*along + front.across().dotProduct(sun)*across;
        double brightness = day * (1 + .38*facing) * (front.electrical() ? .69 : .93) * (1 - .19 * front.precipitation());
        // UVs are two exact 24-bit integers. Two-block horizontal units, half-block
        // vertical units. Store the basis choice too, to avoid a float seam at .92.
        int length = Math.clamp(Math.round(front.length()*width*.5), 1, 4095);
        int breadth = Math.clamp(Math.round(front.width()*width*.5), 1, 4095);
        int height = Math.clamp(Math.round(top - base), 2, 1023);
        int angle = ((int)Math.round(yaw * (8192 / (Math.PI * 2)))) & 8191;
        int axes = length + 4096*breadth;
        int tilt = height + 1024*angle + (Math.abs(up.y) > .92 ? 8388608 : 0);
        int tint = Math.clamp(Math.round(brightness*255), 0, 255);
        int glow = Math.clamp(Math.round(flash*255), 0, 255);
        int density = Math.clamp(Math.round(intensity*255), 0, 255);
        int seed = ((int)front.id() & 31) << 3;
        for (int corner : BOX) {
            out.vertex((float)centre.x,(float)centre.y,(float)centre.z)
                    .texture(axes,tilt).color(tint, seed | corner, glow, density);
        }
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
    private static void shower(BufferBuilder out, StormFront f, Vec3d eye, int radius, double fade,
                               double distance, double daylight, double flash, long tick) {
        var up = f.centre().normalize();
        double opacity = fade * f.precipitation() * (1 - RegionalCloudProfile.ramp(6500,11500,distance));
        double glow = Math.min(1, daylight*(.56 + .36 * RegionalWeather.snowFraction(f.centre(),radius,tick)) + flash*.38);
        for (int i = -4; i <= 4; i++) {
            var centre = f.centre().add(f.across().multiply(f.width() * i * .16));
            var top = centre.normalize().multiply(radius + RegionalWeather.BASE + 38 + (f.stratiform()?94:0)).subtract(eye);
            var wind = f.heading().multiply(f.electrical() ? 72 : 38);
            var base = top.add(wind).subtract(up.multiply(f.stratiform()?289:195));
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

    private static void vertex(BufferBuilder out, Vec3d p, double brightness, double alpha) {
        float c = (float)Math.clamp(brightness, 0, 1);
        out.vertex((float)p.x, (float)p.y, (float)p.z).color(c*.92f,c*.96f,c,(float)alpha);
    }

    private static void rain(WorldRenderContext ctx, Vec3d up, long tick, float partial) {
        Vec3d x = (Math.abs(up.y) < .9 ? new Vec3d(0,1,0) : new Vec3d(0,0,1)).crossProduct(up).normalize();
        Vec3d z = up.crossProduct(x);
        var fall = local.wind().multiply(.026 - snow*.018).subtract(up.multiply(.94 - .83*snow));
        var eye = ctx.camera().getPos();
        double ax = x.dotProduct(eye), az = z.dotProduct(eye);
        double time = (tick % 20 + partial) * .8 + up.dotProduct(eye);
        double flakes = (tick % 80 + partial) * .2 + up.dotProduct(eye);
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        int count = (int)(112 * local.rain());
        for (int i=0; i<count; i++) {
            double dx = wrap(i * 3.83 - ax), dz = wrap(i * 7.79 - az);
            boolean ice = ((i * 37) % 113) < snow * 113;
            if (ice) dx = wrap(dx + .4*Math.sin(i+flakes*.392699));
            double y = wrap(i * 5.29 - (ice ? flakes : time));
            var top = x.multiply(dx).add(z.multiply(dz)).add(up.multiply(y));
            // A very close streak used to fill the cockpit during a roll. Keep
            // the ribbon edge-on to the fall and its projected width bounded.
            double distance = top.length();
            double fade = RegionalCloudProfile.ramp(.95, 2.65, distance)
                    * (1 - RegionalCloudProfile.ramp(7, 8, distance));
            if (fade <= 0) continue;
            var ribbon = fall.crossProduct(top).normalize();
            var width = ribbon.multiply(Math.min(ice ? .067 : .018, distance * (ice ? .009 : .003)));
            var bottom = top.add(fall.multiply(ice ? 1 : .48));
            vertex(out, top, .9, fade * (ice ? .64 : .03));
            vertex(out, top.add(width), .9, fade * (ice ? .64 : .03));
            vertex(out, bottom.add(width), .9, fade * (ice ? .54 : .32));
            vertex(out, bottom, .9, fade * (ice ? .54 : .32));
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
