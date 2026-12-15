package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.mixin.CoastNoiseAccessor;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.noise.NoiseConfig;

import java.lang.ref.WeakReference;

/** Seeded, three-dimensional coastline. Sampling a direction on the reference sphere
 * makes the bottom of each sea independent of the radial sample depth. */
public final class PlanetCoast {
    private static final RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> FAULT =
            RegistryKey.of(RegistryKeys.NOISE_PARAMETERS, Identifier.of("drmd", "continuum_faults"));
    private static final DensityFunction.NoisePos ORIGIN = new DensityFunction.UnblendedNoisePos(0,0,0);
    public static final int SEA_DEPTH = 1;
    static final int MAX_BASIN = 34;
    private PlanetCoast() {}

    // The bound fault noise is immutable. Its origin is invariant under the
    // router's XZ/Y multipliers. Compare by identity (different worlds can
    // have equal noise settings) and never keep a discarded router alive.
    static long seed(DensityFunction fault) {
        var cache = LOCAL.get();
        if (cache.source == null || !cache.source.refersTo(fault)) {
            cache.seed = Double.doubleToLongBits(fault.sample(ORIGIN));
            cache.source = new WeakReference<>(fault);
        }
        return cache.seed;
    }

    static long seed(Object context) {
        return seed(((CoastNoiseAccessor) context).drmd$coastNoise());
    }

    public static long seed(NoiseConfig config) {
        return Double.doubleToLongBits(config.getOrCreateSampler(FAULT).sample(0,0,0));
    }

    private static final long X = 0x9e3779b97f4a7c15L, Y = 0xbf58476d1ce4e5b9L, Z = 0x94d049bb133111ebL;
    private static double value(long h) {
        h = (h ^ (h >>> 30)) * Y;
        h = (h ^ (h >>> 27)) * Z;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-52 - 1;
    }

    private static double fade(double t) { return t * t * (3 - 2*t); }
    private static double lerp(double a, double b, double f) { return a + (b-a)*f; }

    /** Vertical runs in a cube usually stay in one cell of each octave. The
     * eight corner values depend on h alone, including the seed. Each worker
     * retains a few cells of primitives and no references to worlds or chunks. */
    private static final class Corners {
        private long hash;
        private boolean valid;
        private double a,b,c,d,e,f,g,h;

        private void fill(long key) {
            hash = key;
            a = value(key);
            b = value(key+X);
            c = value(key+Y);
            d = value(key+Y+X);
            e = value(key+Z);
            f = value(key+Z+X);
            g = value(key+Y+Z);
            h = value(key+Y+Z+X);
            valid = true;
        }

        double noise(long seed, double x, double y, double z) {
            int i = (int)Math.floor(x), j = (int)Math.floor(y), k = (int)Math.floor(z);
            long key = seed + i*X + j*Y + k*Z;
            if (!valid || hash != key) fill(key);
            double u = fade(x-i), v = fade(y-j), w = fade(z-k);
            // Preserve the original interpolation order for existing saves.
            return lerp(lerp(lerp(a,b,u),lerp(c,d,u),v),
                    lerp(lerp(e,f,u),lerp(g,h,u),v),w);
        }
    }

    private static final class Octaves {
        WeakReference<DensityFunction> source;
        long seed;
        final Corners macro = new Corners(), shelves = new Corners(), detail = new Corners(), bay = new Corners();
        final Corners iceFront = new Corners(), iceWind = new Corners();
    }
    private static final ThreadLocal<Octaves> LOCAL = ThreadLocal.withInitial(Octaves::new);

    /** Height relative to the geological surface. The sea lies one block below it. */
    public static double height(PlanetScale scale, double x, double y, double z, double depth, long seed) {
        double radius = scale.earthRadius();
        double inv = 1 / (radius - depth);
        double u = x*inv, v = (y-scale.earthCenterY())*inv, w = z*inv;
        var cells = LOCAL.get();
        double macro = cells.macro.noise(seed, u*11, v*11, w*11);
        double shelves = cells.shelves.noise(seed+X, u*53, v*53, w*53);
        double detail = cells.detail.noise(seed+Y,u*radius/128,v*radius/128,w*radius/128);
        double base = 54*macro + 20*shelves + 6*detail - 13;
        // The two caps have opposite drainage. Perturb both margins with the
        // same 3-D continental field, never longitude or world-space Y.
        double latitude = Math.abs(v);
        if (latitude > .84) {
            double front = latitude + .018*macro + .006*shelves;
            double belt = fade(Math.clamp((front-.86)/.055,0,1));
            double cap = fade(Math.clamp((front-.94)/.038,0,1));
            // At the north pole the shelf encloses a basin with scattered
            // raised islands. At the south pole a strait surrounds an ice cap.
            double shelf = v>0 ? 4+30*macro+14*shelves : -22+19*macro+11*shelves;
            double polar = v>0 ? -19+21*macro+9*shelves : 17+15*macro+8*shelves;
            base = lerp(base,lerp(shelf,polar,cap)+5*detail,belt);
        }
        double height = Math.clamp(base, -MAX_BASIN, 36);
        // Reserve a persistent shipping channel beyond the quay. Project to
        // sea level before cutting so the channel cannot drift with depth.
        if (v>0 && w<0 && Math.abs(Math.abs(u)*radius-BabelComplex.ORBIT_NODE)<128) {
            var site=BabelComplex.site(scale,seed);
            double across=Math.abs(u*radius-site.x()), along=-w*radius;
            double width=fade(Math.clamp((124-across)/64,0,1));
            double mouth=fade(Math.clamp((along-560)/88,0,1))
                    *fade(Math.clamp((2048-along)/384,0,1));
            height=lerp(height,Math.min(height,-25+5*detail),width*mouth);
        }
        // A dry landing headland leads east to both entrances. The northern bay is
        // present even on continental seeds. Blend into the native coast over 160 m.
        if (v > 0 && Math.abs(x)<640 && Math.abs(z)<640) {
            double east = u*radius, south = w*radius;
            double edge = Math.max(Math.abs(east-112), Math.abs(south-8));
            double weight = fade(Math.clamp((432-edge)/160,0,1));
            double shore = south + 56 + 10*detail + 5*cells.bay.noise(seed+Z,east/60,0,south/60);
            double cape = lerp(-21 + 6*detail, 5 + 3*detail, fade(Math.clamp((shore+52)/92,0,1)));
            double landing = Math.max(Math.abs(east-8),Math.abs(south-8));
            cape = lerp(4.5,cape,fade(Math.clamp((landing-22)/28,0,1)));
            height = lerp(height,cape,weight);
        }
        return height;
    }

    static double iceDrift(long seed, double x, double latitudeSin, double z) {
        var cells = LOCAL.get();
        double front = cells.iceFront.noise(seed^X, x/1536, latitudeSin*19, z/1536);
        double wind = cells.iceWind.noise(seed^Z, x/112, latitudeSin*53, z/112);
        return .72*front + .28*wind;
    }

    /** Same reference sphere coordinates and surface layer as the block pass. */
    public static int polarTint(PlanetScale scale, long seed, double x, double latitudeSin,
                                double z, double height, int rgb) {
        var layer = PolarIce.at(scale, seed, x, latitudeSin, z, height, 0);
        return layer == PolarIce.NONE ? rgb : layer.colour;
    }

    static PolarIce ice(PlanetScale scale, int x, int y, int z, double depth, double relief, long seed) {
        if (depth < -36 || depth >= 33) return PolarIce.NONE;
        double inv = 1 / (scale.earthRadius() - depth);
        double projection = scale.earthRadius()*inv;
        return PolarIce.at(scale, seed, x*projection, (y-scale.earthCenterY())*inv, z*projection,
                relief, depth + Math.max(-SEA_DEPTH, relief));
    }

    /** Exterior 6DoF viewpoints clear of the landing and harbour approaches.
     * Even on the lower face there is room between this point and the save limit. */
    public static BlockPos iceView(PlanetScale scale, boolean north) {
        int z = 2048;
        double shell = scale.earthRadius()+48;
        int dy = (int)Math.ceil(Math.sqrt(shell*shell - (double)z*z));
        return new BlockPos(0,scale.earthCenterY() + (north ? dy : -dy),z);
    }

    static BlockState material(PlanetScale scale, int x, int y, int z, double depth, long seed) {
        if (depth > MAX_BASIN + 5) return Blocks.STONE.getDefaultState();
        double relief = height(scale,x,y,z,depth,seed);
        switch (ice(scale,x,y,z,depth,relief,seed)) {
            case SNOW -> { return Blocks.SNOW_BLOCK.getDefaultState(); }
            case PACKED -> { return Blocks.PACKED_ICE.getDefaultState(); }
            case BLUE -> { return Blocks.BLUE_ICE.getDefaultState(); }
            case NONE -> { }
        }
        double cover = depth + relief;
        if (cover < 0 && depth >= SEA_DEPTH) return Blocks.WATER.getDefaultState();
        if (cover > 4) return Blocks.STONE.getDefaultState();
        if (relief <= 1.5) {
            // Sandstone stays attached on the lower hemisphere, unlike falling sand.
            return (relief < -12 ? Blocks.CLAY : Blocks.SANDSTONE).getDefaultState();
        }
        if (relief > 27) return Blocks.ANDESITE.getDefaultState();
        if (cover < 1.2 && y > scale.earthCenterY()) return Blocks.GRASS_BLOCK.getDefaultState();
        return Blocks.DIRT.getDefaultState();
    }

    /** Beyond the sea surface ordinary -Y gravity would drain water into space. */
    public static boolean crossesSea(PlanetScale scale, int x, int y, int z, int tx, int ty, int tz) {
        double r = scale.earthRadius() - SEA_DEPTH;
        double a = y - scale.earthCenterY(), b = ty - scale.earthCenterY();
        return (double)x*x + a*a + (double)z*z <= r*r && (double)tx*tx + b*b + (double)tz*tz > r*r;
    }
}
