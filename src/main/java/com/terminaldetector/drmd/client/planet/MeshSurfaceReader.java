package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SurfaceRelief;
import com.terminaldetector.drmd.world.store.SurfaceStore;

import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.planet.PlanetMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;

/** Keeps neighbouring footprints at each detail level while a worker traverses the horizon rings. */
final class MeshSurfaceReader {
    private final java.util.function.LongFunction<SurfaceSection> source;
    // Client sections are replaced, never mutated. Pin only keys overwritten during
    // this build, including the absence of a section that arrives for the first time.
    private final java.util.concurrent.ConcurrentHashMap<Long,java.util.Optional<SurfaceSection>> before =
            new java.util.concurrent.ConcurrentHashMap<>();
    private volatile Long2ObjectOpenHashMap<SurfaceSection> frozen;

    void preserve(long key, SurfaceSection previous) {
        before.putIfAbsent(key, java.util.Optional.ofNullable(previous));
    }

    /** Bound the journal during a packet burst without abandoning the field in flight. */
    void freeze(StreamedObservations observed) {
        frozen = observed.snapshot();
    }

    private SurfaceSection read(long key) {
        // Writer records "before" prior to publishing the replacement. Reading the
        // live value first prevents a racing packet from slipping between lookups.
        var current = source.apply(key);
        var pinned = before.get(key);
        if (pinned != null) return pinned.orElse(null);
        // The writer publishes the bounded snapshot before it stops pinning edits.
        var snapshot = frozen;
        return snapshot == null ? current : snapshot.get(key);
    }
    // Each corner consults four cells. At the coarsest pitches a footprint is only one
    // cell, so remembering a single entry would repeat all lookups for every corner.
    private final long[] keys = new long[(SectionKey.MAX_LEVEL + 1) * 16];
    private final SurfaceSection[] sections = new SurfaceSection[keys.length];
    private final long[] parentKeys = new long[SectionKey.MAX_LEVEL + 1];
    private final SurfaceSection[] parents = new SurfaceSection[parentKeys.length];

    private final EarthRelief relief;
    private final PlanetScale scale;
    private final HorizonChart chart;
    private final RecentSurfaceTiles.Snapshot recent;

    MeshSurfaceReader(SurfaceStore source) { this(source, null); }

    MeshSurfaceReader(SurfaceStore source, EarthRelief relief) {
        this(source::peek, relief, null);
    }

    MeshSurfaceReader(java.util.function.LongFunction<SurfaceSection> source, EarthRelief relief, RecentSurfaceTiles.Snapshot recent) {
        this(source,relief,recent,null);
    }

    MeshSurfaceReader(java.util.function.LongFunction<SurfaceSection> source, EarthRelief relief,
                      RecentSurfaceTiles.Snapshot recent, PlanetScale scale) {
        this(source,relief,recent,scale,null);
    }

    MeshSurfaceReader(java.util.function.LongFunction<SurfaceSection> source, EarthRelief relief,
                      RecentSurfaceTiles.Snapshot recent, PlanetScale scale, HorizonChart chart) {
        this.recent = recent;
        this.relief = relief;
        this.scale = scale;
        this.chart = chart;
        this.source = source;
        Arrays.fill(keys, Long.MIN_VALUE);
        Arrays.fill(parentKeys, Long.MIN_VALUE);
    }

    double eyeGround(double x, double z, long seed, boolean nativeWorld) {
        return SurfaceInterpolation.groundHeight(x,z,SectionKey.BASE_CELL,this::height,
                (sx,sz) -> PlanetClientState.groundEstimate((int)sx,(int)sz,seed,nativeWorld,relief,scale));
    }

    private SurfaceSection section(int x, int z, int level) {
        if (chart != null) {
            // Each measured cell stores radial altitude. Never look up a polar
            // XZ column or its MAX mips when travelling on another face.
            int slot = ((z >> 9) & 3)*4 + ((x >> 9) & 3);
            long key = chart.key(x,z);
            if (keys[slot] != key) {
                sections[slot] = read(key);
                keys[slot] = key;
            }
            return sections[slot];
        }
        int footprint = recent == null ? level : Math.max(0, level - RecentSurfaceTiles.LEVELS);
        int sx = SectionKey.sectionOf(x, footprint), sz = SectionKey.sectionOf(z, footprint);
        int slot = 16 * level + 4 * (sz & 3) + (sx & 3);
        long key = SectionKey.of(footprint, sx, sz);
        if (keys[slot] != key) {
            SurfaceSection local = level == 0 || recent == null ? null : recent.projected(x, z, level);
            if (local == null) {
                long parent = footprint == level ? key : SectionKey.of(level, sx >> (level - footprint), sz >> (level - footprint));
                if (parentKeys[level] != parent) {
                    parents[level] = read(parent);
                    parentKeys[level] = parent;
                }
                local = parents[level];
            }
            sections[slot] = local;
            keys[slot] = key;
        }
        return sections[slot];
    }

    boolean coast() { return chart != null || relief != null && relief.canRefine(); }

    // The row walk visits each corner from four tiles. Share noise and projection
    // between these visits, not measurements, which always win on the next build.
    private long[] pairs;
    private float[] elevations;
    private float[] projected;
    private int[] albedo;
    private int sample(int x,int z) {
        if (pairs == null) {
            pairs=new long[4096];
            elevations=new float[pairs.length];
            projected=new float[pairs.length];
            albedo=new int[pairs.length];
            Arrays.fill(elevations,Float.NaN);
        }
        long key=((long)x<<32) | (z&0xffffffffL);
        int slot=(int)((key*0x9e3779b97f4a7c15L)>>>52);
        if (pairs[slot]!=key || Float.isNaN(elevations[slot])) {
            pairs[slot]=key;
            albedo[slot]=-1;
            elevations[slot]=chart == null ? relief.coastElevation(x,z)
                    : (float)chart.face().elevation(scale,chart.salt(),x,z);
            projected[slot]=chart == null ? relief.surfaceY(x,z,elevations[slot])
                    : chart.estimate(x,z,elevations[slot]);
        }
        return slot;
    }

    int coastColour(int x, int z) {
        int slot = sample(x,z);
        if (albedo[slot] < 0) albedo[slot] = chart == null ? relief.coastColour(x,z,elevations[slot])
                : chart.face().colour(scale,chart.salt(),x,z,elevations[slot]);
        return albedo[slot];
    }

    float fineHeight(int x,int z) {
        SurfaceSection s=surveyed(x,z,0);
        if (s==null) return terrain(x,z);
        int a=SectionKey.cellInSection(x,0), b=SectionKey.cellInSection(z,0);
        int quadrant=((x&8)>>3) | ((z&8)>>2);
        float elevation = s.surfaceY(a,b) - SurfaceRelief.units(s.relief(a,b),quadrant)/256f;
        return chart == null ? elevation : chart.project(x,z,elevation);
    }

    private float terrain(int x,int z) {
        int slot=sample(x,z);
        return projected[slot];
    }

    float height(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        if (chart != null) {
            int i=SectionKey.cellInSection(x,0), j=SectionKey.cellInSection(z,0);
            return section != null && section.known(i,j)
                    ? chart.project(x,z,section.reliefY(i,j)) : terrain(x,z);
        }
        float h = section == null ? SurfaceSection.NO_HEIGHT
                : section.reliefY(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
        if (h != SurfaceSection.NO_HEIGHT || relief == null) return h;
        if (coast()) return terrain(x,z);
        short estimate = relief.height(x, z);
        return relief.flat() || relief.spherical() || estimate == SurfaceSection.NO_HEIGHT ? estimate : (short) Math.max(PlanetMap.SEA_LEVEL, estimate);
    }

    /** No generated fallback. A finer reconstruction needs independent measurements. */
    boolean measured(int x,int z,int level) {
        return surveyed(x,z,chart == null ? level : 0) != null;
    }

    SurfaceSection surveyed(int x, int z, int level) {
        // Chart L0 is a real observation. Never claim a complete quartet of
        // measurements for a coarser ring by reusing a single cell.
        if (chart != null && level > 0) return null;
        var tile = section(x,z,level);
        return tile != null && tile.known(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level))
                ? tile : null;
    }

    long relief(int x, int z, int level) {
        if (chart != null && level > 0) return 0;
        var section = section(x, z, level);
        return section == null ? 0L : section.relief(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
    }

    // The four corners, colour filter and optional inset geometry all consult
    // the same children. Reuse a few scan lines per build, including failed reads.
    private final Footprint[] footprints = new Footprint[4 * 128];

    private static final class Footprint {
        int level, x, z, u, v, colour;
        SurfaceSection children;
        float parentY, weight;

        double corner(int dx, int dz) {
            if (weight == 0) return parentY;
            return parentY + (children.reliefY(u + dx, v + dz) - parentY) * (double) weight;
        }
    }

    /** Return a complete quartet only if it still reduces to this parent. A
     * replacement packet can change the cuts without moving the highest point. */
    private Footprint footprint(int x, int z, int level) {
        if (level <= 0 || level > SectionKey.MAX_LEVEL) return null;
        int pitch = SectionKey.cellSize(level);
        int shift = Integer.numberOfTrailingZeros(pitch);
        int cx = x >> shift, cz = z >> shift;
        int slot = ((cz & 3) << 7) | (cx & 127);
        Footprint f = footprints[slot];
        if (f == null) footprints[slot] = f = new Footprint();
        else if (f.level == level && f.x == cx && f.z == cz) return f.children == null ? null : f;
        f.level = level;
        f.x = cx;
        f.z = cz;
        f.children = null;
        x = cx * pitch;
        z = cz * pitch;
        var parent = surveyed(x,z,level);
        if (parent == null) return null;
        var children = surveyed(x,z,level-1);
        if (children == null) return null;
        int u = SectionKey.cellInSection(x,level-1), v = SectionKey.cellInSection(z,level-1);
        int px = SectionKey.cellInSection(x,level), pz = SectionKey.cellInSection(z,level);
        float parentTop = parent.surfaceY(px,pz);
        long profile = parent.relief(px,pz);
        int rb = 0, green = 0, peakColour = 0;
        float peak = Float.NEGATIVE_INFINITY, floor = Float.POSITIVE_INFINITY;
        // Match the tie order and quarter-height reductions in SurfaceSection.mipFrom.
        for (int i=0;i<4;i++) {
            int dx = i>>1, dz = i&1;
            int a = u+dx, b = v+dz;
            if (!children.known(a,b)) return null;
            int colour = children.colour(a,b);
            float height = children.surfaceY(a,b);
            int loss = height == parentTop ? Math.round(SurfaceRelief.mean(children.relief(a,b))*256f) : 0;
            if (loss != SurfaceRelief.units(profile,dx+2*dz)) return null;
            if (height > peak) {
                peak = height;
                peakColour = colour;
            }
            floor = Math.min(floor,height);
            rb += colour & 0xff00ff;
            green += colour & 0xff00;
        }
        if (peak != parentTop || peakColour != parent.colour(px,pz)) return null;
        f.children = children;
        f.u = u;
        f.v = v;
        f.parentY = parent.reliefY(px,pz);
        f.colour = peak-floor >= pitch/8f ? -1 : ((rb>>2)&0xff00ff) | ((green>>2)&0xff00);
        // Ease in the finer slope as relief grows from 1/8 to 1/4 of the pitch.
        float t = Math.clamp((peak-floor)*8f/pitch-1f, 0f, 1f);
        f.weight = t*t*(3-2*t);
        return f;
    }

    /** A MAX mip puts an isolated roof at all four corners and fills cuts
     * crossing the seam. At a fully surveyed join use each touching child's
     * elevation. Incomplete joins stay on the original shared coarse edge. */
    double refinedCorner(int x, int z, int level) {
        int pitch = SectionKey.cellSize(level);
        double sum = 0;
        for (int dz=0; dz<2; dz++) for (int dx=0; dx<2; dx++) {
            Footprint f = footprint(x-dx*pitch,z-dz*pitch,level);
            if (f == null) return Double.NaN;
            sum += f.corner(dx,dz);
        }
        return sum * .25;
    }

    SurfaceSection steepChildren(int x, int z, int level) {
        Footprint f = footprint(x,z,level);
        return f == null || f.colour >= 0 ? null : f.children;
    }

    /** Use area colour only for a complete, matching, low-relief footprint. */
    int areaColour(int x,int z,int level) {
        return areaColour(x,z,level,null);
    }

    int areaColour(int x,int z,int level,int[] materials) {
        Footprint f = footprint(x,z,level);
        if (f == null || f.colour < 0) return -1;
        if (materials != null) for (int i=0; i<4; i++)
            materials[i] = f.children.colour(f.u+(i&1), f.v+(i>>1));
        return f.colour;
    }

    int colour(double worldX, double worldZ, int level) {
        if (chart != null) level = 0;
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        int col = SectionKey.cellInSection(x, level), row = SectionKey.cellInSection(z, level);
        if (section != null && section.known(col, row)) return section.colour(col, row);
        if (relief == null) return 0;
        if (relief.flat()) return relief.flatColour();
        if (coast()) return Math.max(0,coastColour(x,z));
        float h=relief.elevation(x, z);
        if (h == SurfaceSection.NO_HEIGHT) return 0;
        if (relief.spherical()) {
            int colour = h < -12 ? 0x123e68 : h < -1 ? 0x24638a
                    : h <= 2 ? 0xbfa978 : h > 27 ? 0x77756b : 0x49773e;
            return relief.polarTint(x,z,h,colour);
        }
        if (h < 49) return 0x123e68;
        if (h < PlanetMap.SEA_LEVEL) return 0x24638a;
        if (h < 66) return 0xac9e6d;
        if (h < 110) return 0x426739;
        return h < 148 ? 0x77756b : 0xc2ced3;
    }
}
