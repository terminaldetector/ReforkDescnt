package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.mixin.WeatherSeedAccessor;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import java.util.ArrayList;
import java.util.List;

/** Deterministic, read-only front API shared by the authoritative simulation and presentation.
 * No retained worlds, generated chunks, entity scans, additional packets or off-thread world reads. */
public final class RegionalWeather {
    public static final int BASE = 165;
    public static final int TOP = 390;
    public static final Sample CLEAR = new Sample(0, 0, 0, 0, Vec3d.ZERO, null);
    private RegionalWeather() {}

    public record Sample(float cloud, float rain, float thunder, float flash, Vec3d wind, StormFront front) {
        /** No lasting damage. A covered drive never misses an electrical pulse. */
        public boolean interference(long tick) {
            return thunder > .62 && front != null && front.pulseAge(tick) < 16;
        }
    }

    public static long seed(World world) {
        return ((WeatherSeedAccessor)world.getBiomeAccess()).drmd$weatherSeed();
    }

    /** Reuse neighbouring fronts across the many bodies in one physics frame. */
    private static final ThreadLocal<Neighbourhood> NEARBY = ThreadLocal.withInitial(Neighbourhood::new);
    private static final class Neighbourhood {
        long seed, tick;
        int x, y, z, radius;
        final List<StormFront> fronts = new ArrayList<>(12);
        List<StormFront> get(long salt, long time, int size, Vec3d surface) {
            int i = cell(surface.x), j = cell(surface.y), k = cell(surface.z);
            if (seed != salt || tick != time || radius != size || x != i || y != j || z != k) {
                seed = salt; tick = time; radius = size; x = i; y = j; z = k;
                fronts.clear();
                collect(fronts, salt, time, size, i, j, k, 2);
            }
            return fronts;
        }
    }

    private static int cell(double x) { return (int)Math.floor(x / StormFront.STEP + .5); }

    public static void visibleFronts(List<StormFront> result, long seed, long time, int radius,
                                     Vec3d surface, double range) {
        result.clear();
        int reach = (int)Math.ceil(range / StormFront.STEP) + 2;
        collect(result, seed, time, radius, cell(surface.x), cell(surface.y), cell(surface.z), Math.min(12, reach));
        result.removeIf(front -> front.centre().squaredDistanceTo(surface) > range * range);
    }

    private static void collect(List<StormFront> result, long seed, long tick, int radius,
                                int x, int y, int z, int n) {
        for (int i = x-n; i <= x+n; i++) for (int j = y-n; j <= y+n; j++) for (int k = z-n; k <= z+n; k++) {
            var front = StormFront.at(seed, tick, radius, i, j, k);
            if (front != null) result.add(front);
        }
    }

    /** One synchronous smoke update. Keep the section lookup local to this
     * batch so changes to roofs and cube residency are visible next tick. */
    public static final class WindBatch {
        private final World world;
        private final D6ChunkPos[] cubes = new D6ChunkPos[16];
        private final WorldChunk[] columns = new WorldChunk[16];

        public WindBatch(World world) { this.world = world; }

        public Vec3d wind(Vec3d at) {
            return sample(world, at, this).wind();
        }

        private WorldChunk loaded(D6ChunkPos cube) {
            int slot = (cube.x() * 3 + cube.y() * 5 + cube.z() * 7) & 15;
            if (!cube.equals(cubes[slot])) {
                columns[slot] = CubicAvailability.fullColumnAt(world, cube);
                cubes[slot] = cube;
            }
            return columns[slot];
        }
    }

    public static Sample sample(World world, Vec3d position) {
        return sample(world, position, null);
    }

    private static Sample sample(World world, Vec3d position, WindBatch batch) {
        var scale = PlanetScale.of(world);
        if (scale == null) return CLEAR;
        var relative = position.subtract(0, scale.earthCenterY(), 0);
        var weather = sample(seed(world), world.getTime(), scale.earthRadius(), relative, true);
        if (weather == CLEAR) return CLEAR;
        return exposed(world, position, relative.normalize(), batch) ? weather : CLEAR;
    }

    static Sample sample(long seed, long time, int radius, Vec3d relative, boolean exposed) {
        double r = relative.length(), altitude = r - radius;
        if (!exposed || altitude <= -96 || altitude >= 1152 || !Double.isFinite(r) || r < 1) return CLEAR;
        Vec3d up = relative.multiply(1/r);
        Vec3d surface = up.multiply(radius);
        double cloud = 0, rain = 0, thunder = 0;
        StormFront storm = null;
        Vec3d wind = Vec3d.ZERO;
        for (var front : NEARBY.get().get(seed, time, radius, surface)) {
            double strength = front.intensityAt(surface);
            if (strength <= 0) continue;
            cloud = Math.max(cloud, strength);
            rain = Math.max(rain, strength * front.moisture());
            if (front.electrical() && strength > thunder) {
                thunder = strength;
                storm = front;
            }
            wind = wind.add(front.heading().multiply(strength * (front.electrical() ? 16 : 8)));
        }
        if (cloud == 0) return CLEAR;
        double density = AtmosphereColumn.sample(altitude, 0, 2000).density() * StormFront.smooth(-96,-32,altitude);
        double wet = density * (1 - StormFront.smooth(BASE, TOP, altitude));
        wind = wind.subtract(up.multiply(wind.dotProduct(up)));
        wind = wind.multiply(density * Math.min(1, 18 / Math.max(1,wind.length())));
        return new Sample((float)(cloud*density), (float)(rain*wet), (float)(thunder*density),
                storm == null ? 0 : (float)(storm.flash(time)*thunder*density), wind, storm);
    }

    /** Probe the actual local roof. A world heightmap would treat the Moon as a ceiling.
     * An unavailable cube is not evidence of open sky. */
    static boolean exposed(World world, Vec3d position, Vec3d up) {
        return exposed(world, position, up, null);
    }

    private static boolean exposed(World world, Vec3d position, Vec3d up, WindBatch batch) {
        var pos = new BlockPos.Mutable();
        D6ChunkPos cube = null;
        net.minecraft.world.chunk.ChunkSection section = null;
        double stride = 1 / Math.max(Math.abs(up.y), Math.max(Math.abs(up.x), Math.abs(up.z)));
        for (int i = 1; i <= 32; i++) {
            double d = stride * i;
            pos.set(position.x + d*up.x, position.y + d*up.y, position.z + d*up.z);
            int x = pos.getX() >> 4, y = pos.getY() >> 4, z = pos.getZ() >> 4;
            if (cube == null || cube.x() != x || cube.y() != y || cube.z() != z) {
                cube = new D6ChunkPos(x,y,z);
                var chunk = batch == null ? CubicAvailability.fullColumnAt(world, cube) : batch.loaded(cube);
                if (chunk == null) return false;
                section = chunk.getSection(world.getSectionIndex(pos.getY()));
                if (section == null) return false;
            }
            if (section.isEmpty()) continue;
            var state = section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
            if (!state.isAir() && (!state.getFluidState().isEmpty() || state.blocksMovement())) return false;
        }
        return true;
    }

    public static boolean interference(World world, BlockPos pos) {
        return PlanetScale.of(world) != null && sample(world, Vec3d.ofCenter(pos)).interference(world.getTime());
    }
}
