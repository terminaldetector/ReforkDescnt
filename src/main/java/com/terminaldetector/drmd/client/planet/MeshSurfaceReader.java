package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SurfaceStore;

import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.world.planet.PlanetMap;
import java.util.Arrays;

/** Keeps neighbouring footprints at each detail level while a worker traverses the horizon rings. */
final class MeshSurfaceReader {
    private final java.util.function.LongFunction<SurfaceSection> source;
    // Client sections are replaced, never mutated. Pin only keys overwritten during
    // this build, including the absence of a section that arrives for the first time.
    private final java.util.concurrent.ConcurrentHashMap<Long,java.util.Optional<SurfaceSection>> before =
            new java.util.concurrent.ConcurrentHashMap<>();

    void preserve(long key, SurfaceSection previous) {
        before.putIfAbsent(key, java.util.Optional.ofNullable(previous));
    }

    private SurfaceSection read(long key) {
        // Writer records "before" prior to publishing the replacement. Reading the
        // live value first prevents a racing packet from slipping between lookups.
        var current = source.apply(key);
        var pinned = before.get(key);
        return pinned == null ? current : pinned.orElse(null);
    }
    // Each corner consults four cells. At the coarsest pitches a footprint is only one
    // cell, so remembering a single entry would repeat all lookups for every corner.
    private final long[] keys = new long[(SectionKey.MAX_LEVEL + 1) * 16];
    private final SurfaceSection[] sections = new SurfaceSection[keys.length];
    private final long[] parentKeys = new long[SectionKey.MAX_LEVEL + 1];
    private final SurfaceSection[] parents = new SurfaceSection[parentKeys.length];

    private final EarthRelief relief;
    private final RecentSurfaceTiles.Snapshot recent;

    MeshSurfaceReader(SurfaceStore source) { this(source, null); }

    MeshSurfaceReader(SurfaceStore source, EarthRelief relief) {
        this(source::peek, relief, null);
    }

    MeshSurfaceReader(java.util.function.LongFunction<SurfaceSection> source, EarthRelief relief, RecentSurfaceTiles.Snapshot recent) {
        this.recent = recent;
        this.relief = relief;
        this.source = source;
        Arrays.fill(keys, Long.MIN_VALUE);
        Arrays.fill(parentKeys, Long.MIN_VALUE);
    }

    private SurfaceSection section(int x, int z, int level) {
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

    boolean coast() { return relief != null && relief.canRefine(); }

    // The row walk visits each corner from four tiles. Share noise and projection
    // between these visits, not measurements, which always win on the next build.
    private long[] pairs;
    private float[] elevations;
    private float[] projected;
    private int sample(int x,int z) {
        if (pairs == null) {
            pairs=new long[4096];
            elevations=new float[pairs.length];
            projected=new float[pairs.length];
            Arrays.fill(elevations,Float.NaN);
        }
        long key=((long)x<<32) | (z&0xffffffffL);
        int slot=(int)((key*0x9e3779b97f4a7c15L)>>>52);
        if (pairs[slot]!=key || Float.isNaN(elevations[slot])) {
            pairs[slot]=key;
            elevations[slot]=relief.coastElevation(x,z);
            projected[slot]=relief.surfaceY(x,z,elevations[slot]);
        }
        return slot;
    }

    float fineHeight(int x,int z) {
        SurfaceSection s=surveyed(x,z,0);
        if (s==null) return terrain(x,z);
        int a=SectionKey.cellInSection(x,0), b=SectionKey.cellInSection(z,0);
        int quadrant=((x&8)>>3) | ((z&8)>>2);
        return s.surfaceY(a,b) - com.terminaldetector.drmd.world.store.SurfaceRelief.units(
                s.relief(a,b),quadrant)/256f;
    }

    private float terrain(int x,int z) {
        int slot=sample(x,z);
        return projected[slot];
    }

    float height(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        float h = section == null ? SurfaceSection.NO_HEIGHT
                : section.reliefY(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
        if (h != SurfaceSection.NO_HEIGHT || relief == null) return h;
        if (coast()) return terrain(x,z);
        short estimate = relief.height(x, z);
        return relief.flat() || relief.spherical() || estimate == SurfaceSection.NO_HEIGHT ? estimate : (short) Math.max(PlanetMap.SEA_LEVEL, estimate);
    }

    /** No generated fallback. A finer reconstruction needs independent measurements. */
    SurfaceSection surveyed(int x, int z, int level) {
        var tile = section(x,z,level);
        return tile != null && tile.known(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level))
                ? tile : null;
    }

    long relief(int x, int z, int level) {
        var section = section(x, z, level);
        return section == null ? 0L : section.relief(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
    }

    /** Max-height mips retain a silhouette, but selecting the single winning
     * material aliases flat checkerboards and turns changes of pitch into bands.
     * Use the area colour only for a complete, matching, low-relief footprint. */
    int areaColour(int x,int z,int level) {
        return areaColour(x,z,level,null);
    }

    /** Optional row-major material samples are valid only if this filter succeeds. */
    int areaColour(int x,int z,int level,int[] materials) {
        if (level <= 0 || level > SectionKey.MAX_LEVEL) return -1;
        int pitch = SectionKey.cellSize(level);
        x -= Math.floorMod(x,pitch);
        z -= Math.floorMod(z,pitch);
        var parent = surveyed(x,z,level);
        if (parent == null) return -1;
        var children = surveyed(x,z,level-1);
        if (children == null) return -1;
        int u = SectionKey.cellInSection(x,level-1), v = SectionKey.cellInSection(z,level-1);
        int rb = 0, green = 0, peakColour = 0;
        float peak = Float.NEGATIVE_INFINITY, floor = Float.POSITIVE_INFINITY;
        for (int i=0;i<4;i++) {
            int a = u+(i>>1), b = v+(i&1);
            if (!children.known(a,b)) return -1;
            int colour = children.colour(a,b);
            if (materials != null) materials[(i>>1) + 2*(i&1)] = colour;
            float height = children.surfaceY(a,b);
            if (height > peak) {
                peak = height;
                peakColour = colour;
            }
            floor = Math.min(floor,height);
            rb += colour & 0xff00ff;
            green += colour & 0xff00;
        }
        int px = SectionKey.cellInSection(x,level), pz = SectionKey.cellInSection(z,level);
        if (peak-floor >= pitch/8f || peak != parent.surfaceY(px,pz) || peakColour != parent.colour(px,pz))
            return -1;
        return ((rb>>2)&0xff00ff) | ((green>>2)&0xff00);
    }

    int colour(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        int col = SectionKey.cellInSection(x, level), row = SectionKey.cellInSection(z, level);
        if (section != null && section.known(col, row)) return section.colour(col, row);
        if (relief == null) return 0;
        if (relief.flat()) return relief.flatColour();
        float h;
        if (coast()) {
            int slot=sample(x,z);
            h=elevations[slot];
        } else h=relief.elevation(x, z);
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
