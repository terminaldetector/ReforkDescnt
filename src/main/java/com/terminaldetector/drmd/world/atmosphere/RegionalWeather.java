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

    /** Frozen fraction of the total precipitation in Sample.rain(). The polar
     * thresholds follow PlanetCoast's asymmetric ice margins. The landing bay
     * grades into the ice shelf, without querying terrain or the global Y axis. */
    public static float snowFraction(Vec3d relative,int radius,long tick) {
        double r=relative.length();
        if(radius<=0||!Double.isFinite(r)||r<1)return 0;
        double latitude=relative.y/r;
        double altitude=Math.max(0,r-radius);
        double cold=Math.abs(latitude)-Math.signum(latitude)*.035*StormFront.season(tick)
                +.001*Math.min(altitude,220);
        double border=latitude>0?.919:.902;
        double snow=StormFront.smooth(border-.065,border+.022,cold);
        if(latitude>0) {
            double bay=(relative.x*relative.x+relative.z*relative.z)*(radius/r)*(radius/r);
            double shelf=StormFront.smooth(900*900,1500*1500,bay);
            snow*=shelf+(1-shelf)*StormFront.smooth(40,190,altitude);
        }
        return (float)snow;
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
                collect(fronts,salt,time,size,i,j,k,2,null,0);
            }
            return fronts;
        }
    }

    private static int cell(double x) { return (int)Math.floor(x / StormFront.STEP + .5); }

    public static void visibleFronts(List<StormFront> result, long seed, long time, int radius,
                                     Vec3d surface, double range) {
        result.clear();
        if(radius<=0||!Double.isFinite(range)||range<0||!Double.isFinite(surface.lengthSquared()))return;
        int reach = (int)Math.min(12,Math.ceil(range / StormFront.STEP)+2);
        collect(result,seed,time,radius,cell(surface.x),cell(surface.y),cell(surface.z),reach,surface,range);
    }

    private static void collect(List<StormFront> result, long seed, long tick, int radius,
                                int x, int y, int z, int n,Vec3d surface,double range) {
        // Cull before constructing, rotating or allocating both kinds of fronts.
        // The staggered centre is at most sqrt(3)/2 + .52 + .24 cells from the node.
        double margin=range+1.64*StormFront.STEP;
        for (int i = x-n; i <= x+n; i++) for (int j = y-n; j <= y+n; j++) for (int k = z-n; k <= z+n; k++) {
            if(surface!=null&&surface.squaredDistanceTo(i*(double)StormFront.STEP,j*(double)StormFront.STEP,
                    k*(double)StormFront.STEP)>margin*margin)continue;
            var front = StormFront.at(seed,tick,radius,i,j,k);
            if(front!=null&&(surface==null||front.centre().squaredDistanceTo(surface)<=range*range))result.add(front);
            var bank = StormFront.bank(seed,tick,radius,i,j,k);
            if(bank!=null&&(surface==null||bank.centre().squaredDistanceTo(surface)<=range*range))result.add(bank);
        }
    }

    /** One synchronous smoke update. Keep the section lookup local to this
     * batch so changes to roofs and cube residency are visible next tick. */
    public static final class WindBatch {
        private final World world;
        private final PlanetScale scale;
        private final long salt;
        private final D6ChunkPos[] cubes = new D6ChunkPos[16];
        private final WorldChunk[] columns = new WorldChunk[16];

        public WindBatch(World world) {
            this.world=world;
            scale=PlanetScale.of(world);
            salt=scale==null?0:seed(world);
        }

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
        var scale=batch==null?PlanetScale.of(world):batch.scale;
        if (scale == null) return CLEAR;
        var relative = position.subtract(0, scale.earthCenterY(), 0);
        var weather = sample(batch==null?seed(world):batch.salt, world.getTime(), scale.earthRadius(), relative, true);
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
        // Wind persists through cloud breaks. Blend contributions continuously,
        // even where the strongest rain or thunder switches to another front.
        var background=PlanetCirculation.wind(seed,time,up);
        double wx=background.x, wy=background.y, wz=background.z;
        for (var front : NEARBY.get().get(seed, time, radius, surface)) {
            double strength = front.intensityAt(surface);
            if (strength <= 0) continue;
            cloud = Math.max(cloud, strength);
            rain = Math.max(rain, front.precipitation(strength));
            if (front.electrical() && strength > thunder) {
                thunder = strength;
                storm = front;
            }
            double transport=front.electrical()?14:front.stratiform()?4:7;
            var delta=surface.subtract(front.centre());
            double curl=up.y*strength*(front.electrical()?7:3);
            var heading=front.heading();
            var across=front.across();
            double forward=strength*transport-curl*delta.dotProduct(across)/front.width();
            double lateral=curl*delta.dotProduct(heading)/front.length();
            wx+=heading.x*forward+across.x*lateral;
            wy+=heading.y*forward+across.y*lateral;
            wz+=heading.z*forward+across.z*lateral;
        }
        double density = AtmosphereColumn.sample(altitude, 0, 2000).density() * StormFront.smooth(-96,-32,altitude);
        double wet = density * (1 - StormFront.smooth(BASE, TOP, altitude));
        double normal=wx*up.x+wy*up.y+wz*up.z;
        wx-=normal*up.x;wy-=normal*up.y;wz-=normal*up.z;
        double speedSquared=wx*wx+wy*wy+wz*wz;
        double gain=density*(speedSquared>324?18/Math.sqrt(speedSquared):1);
        var wind=new Vec3d(wx*gain,wy*gain,wz*gain);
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
        var scale=PlanetScale.of(world);
        if(scale==null)return false;
        var point=Vec3d.ofCenter(pos);
        var relative=point.subtract(0,scale.earthCenterY(),0);
        long time=world.getTime();
        // Background wind alone never needs an exposure scan for drill drives.
        return sample(seed(world),time,scale.earthRadius(),relative,true).interference(time)
                &&exposed(world,point,relative.normalize());
    }
}
