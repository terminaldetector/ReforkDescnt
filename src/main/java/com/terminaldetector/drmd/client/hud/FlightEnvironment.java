package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.flight.CrashDamage;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereBand;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.gravity.GravityMount;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.layer.WorldLayer;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.LunarPhase;
import com.terminaldetector.drmd.world.level.PlanetGeology;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.util.Locale;

/** One shared cockpit snapshot. No heightmap lookups, chunk requests or server probes. */
record FlightEnvironment(String location, String conditions, String clearance, String warning, boolean urgent) {
    private static final FlightEnvironment EMPTY = new FlightEnvironment("", "", "", "", false);
    private static final String KEY = "hud.drmd.env.";
    private static WeakReference<ClientWorld> source = new WeakReference<>(null);
    private static FlightEnvironment cached = EMPTY;
    private static int pilot;
    private static long sampled;
    private static Vec3d lastPos = Vec3d.ZERO;
    private static boolean moving;

    static FlightEnvironment sample(MinecraftClient mc, WorldLayer.Display layer, AtmosphereColumn.Sample air) {
        var world = mc.world;
        var player = mc.player;
        if (world == null || player == null || player.getWorld() != world) return EMPTY;
        long now = world.getTime();
        Vec3d pos = player.getPos();
        boolean flying = DescentClientState.enabled && DescentClientState.speed > 1 && !player.isSpectator();
        if (source.get() == world && pilot == player.getId() && flying == moving
                && now >= sampled && now - sampled < 4 && pos.squaredDistanceTo(lastPos) < 24 * 24) return cached;
        if (source.get() != world) source = new WeakReference<>(world);
        pilot = player.getId();
        sampled = now;
        lastPos = pos;
        moving = flying;

        var scale = PlanetScale.of(world);
        boolean moon = MoonGravity.inFlightZone(world, pos);
        var block = player.getBlockPos();
        boolean ring = scale != null && EarthHalo.candidate(scale,block.getX(),block.getY(),block.getZ());
        String location = location(world, layer, air, scale, pos, block, moon, ring);
        String conditions = conditions(world, air, pos, moon);
        String clearance = "", warning = "";
        boolean urgent = false;
        Entity hull = player.hasVehicle() ? player.getVehicle() : player;
        if (layer.insideWorld() && (moon || ring || air == null || air.relativeHeight() < 160)) {
            Vec3d down = moon ? MoonGravity.relativePull(world, pos).normalize()
                    : scale != null && !ring ? new Vec3d(-pos.x, scale.earthCenterY()-pos.y, -pos.z).normalize()
                    : new Vec3d(0,-1,0);
            double gap = distance(hull, down, 32);
            if (gap >= 0) clearance = I18n.translate(KEY+"clearance", Math.round(gap));
        }

        if (flying) {
            // Flight state supplies velocity in blocks/tick, speed in blocks/second.
            // Aim along travel so strafing or flying backwards still gives a warning.
            if (DescentClientState.speed > CrashDamage.THRESHOLD) {
                var velocity = new Vec3d(DescentClientState.velX, DescentClientState.velY, DescentClientState.velZ);
                double gap = distance(hull, velocity.normalize(), Math.min(48, velocity.length() * 12));
                if (gap >= 0) {
                    warning = I18n.translate(KEY+"impact", Math.round(gap));
                    urgent = true;
                }
            }
            if (warning.isEmpty() && DescentClientState.radar && DescentClientState.smokeObscurity >= .2f) {
                long range = Math.round(96 * (1 - .7 * DescentClientState.smokeObscurity));
                warning = I18n.translate(KEY+"smoke", range);
            }
            if (warning.isEmpty() && !moon && scale != null && air != null
                    && air.relativeHeight() > -96 && air.relativeHeight() < 1152) {
                var sample = RegionalWeather.sample(world, pos);
                if (sample.thunder() > .62f) warning = I18n.translate(KEY+"storm");
                else if (sample.wind().lengthSquared() >= 36)
                    warning = I18n.translate(KEY+"wind", Math.round(sample.wind().length()));
            }
        }
        cached = new FlightEnvironment(fit(mc, location), fit(mc, conditions), fit(mc, clearance), fit(mc, warning), urgent);
        return cached;
    }

    private static String location(ClientWorld world, WorldLayer.Display layer, AtmosphereColumn.Sample air,
                                   PlanetScale scale, Vec3d p, BlockPos at, boolean moon, boolean ring) {
        if (!layer.insideWorld()) return layer.title().getString();
        if (moon) {
            double depth = scale != null ? scale.moonDepth(p.x,p.y,p.z)
                    : ContinuumAltitudeProfile.hasCubicMoon(world) ? ArchonMoon.surfaceDepth(p.x,p.y,p.z) : -1;
            return depth >= 0 ? I18n.translate("hud.drmd.archon.depth", Math.round(depth)) : I18n.translate(KEY+"moon");
        }
        if (ring) return I18n.translate(KEY+"halo");
        if (scale != null && air != null) {
            if (air.relativeHeight() < -96) {
                var zone = PlanetGeology.zone(scale, -air.relativeHeight());
                return I18n.translate("hud.drmd.route.zone." + zone.name().toLowerCase(Locale.ROOT));
            }
            if (air.relativeHeight() >= 256 && layer.hasTerrainBiome()) return I18n.translate("hud.drmd.route.orbit");
        }
        // BiomeAccess can choose a neighbouring quart cell. Check its halo before sampling.
        if (layer.hasTerrainBiome() && GravityMount.loadedSpace(world, new Box(at).expand(3))) {
            var key = world.getBiome(at).getKey();
            if (key.isPresent()) {
                var id = key.get().getValue();
                String name = "biome." + id.getNamespace() + "." + id.getPath().replace('/', '.');
                return I18n.hasTranslation(name) ? I18n.translate(name) : id.getPath().replace('_',' ');
            }
        }
        return layer.title().getString();
    }

    private static String conditions(ClientWorld world, AtmosphereColumn.Sample air, Vec3d pos, boolean moon) {
        if (moon) {
            int light = Math.round(100 * LunarPhase.illumination(world, pos));
            return I18n.translate("hud.drmd.moon.phase." + world.getMoonPhase()) + " " + light + "%";
        }
        if (air != null) return I18n.translate(KEY + (air.vacuum() >= 1 ? "vacuum" : air.thinning() >= .5 ? "thin" : "air"));
        if (world.getRegistryKey().equals(World.END)) return I18n.translate(KEY+"vacuum");
        if (!world.getRegistryKey().equals(World.OVERWORLD)) return "";
        return I18n.translate(KEY + switch (AtmosphereBand.at(world, pos.y)) {
            case NEAR_SPACE -> "vacuum";
            case THIN -> "thin";
            default -> "air";
        });
    }

    /** A single centre ray, clipped before any unknown cubic terrain. Missing
     * sections and the end of the measured range are never treated as walls. */
    private static double distance(Entity hull, Vec3d direction, double range) {
        if (!(range > 0) || !(direction.lengthSquared() > .99)) return -1;
        var box = hull.getBoundingBox();
        var start = box.getCenter();
        double radius = .5 * (Math.abs(direction.x) * (box.maxX-box.minX)
                + Math.abs(direction.y) * (box.maxY-box.minY) + Math.abs(direction.z) * (box.maxZ-box.minZ));
        var world = hull.getWorld();
        var end = WorldEditSafety.loadedEnd(world, start, start.add(direction.multiply(range + radius)));
        if (start.squaredDistanceTo(end) < 1e-6) return -1;
        var hit = world.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, hull));
        return hit.getType() == HitResult.Type.BLOCK ? Math.max(0, start.distanceTo(hit.getPos()) - radius) : -1;
    }

    private static String fit(MinecraftClient mc, String text) {
        return mc.textRenderer.getWidth(text) > 110 ? mc.textRenderer.trimToWidth(text, 102) + "…" : text;
    }
}
