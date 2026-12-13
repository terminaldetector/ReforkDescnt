package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SurfaceStore;

import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.world.planet.PlanetMap;
import java.util.Arrays;

/** Keeps the current 32×32 tile at each detail level while a worker traverses the horizon rings. */
final class MeshSurfaceReader {
    private final SurfaceStore source;
    private final long[] keys = new long[SectionKey.MAX_LEVEL + 1];
    private final SurfaceSection[] sections = new SurfaceSection[keys.length];

    private final EarthRelief relief;

    MeshSurfaceReader(SurfaceStore source) { this(source, null); }

    MeshSurfaceReader(SurfaceStore source, EarthRelief relief) {
        this.relief = relief;
        this.source = source;
        Arrays.fill(keys, Long.MIN_VALUE);
    }

    private SurfaceSection section(int x, int z, int level) {
        long key = SectionKey.of(level, SectionKey.sectionOf(x, level), SectionKey.sectionOf(z, level));
        if (keys[level] != key) {
            sections[level] = source.peek(key);
            keys[level] = key;
        }
        return sections[level];
    }

    float height(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        float h = section == null ? SurfaceSection.NO_HEIGHT
                : section.surfaceY(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
        if (h != SurfaceSection.NO_HEIGHT || relief == null) return h;
        short estimate = relief.height(x, z);
        return relief.spherical() || estimate == SurfaceSection.NO_HEIGHT ? estimate : (short) Math.max(PlanetMap.SEA_LEVEL, estimate);
    }

    int colour(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        int col = SectionKey.cellInSection(x, level), row = SectionKey.cellInSection(z, level);
        if (section != null && section.known(col, row)) return section.colour(col, row);
        if (relief == null) return 0;
        short h = relief.elevation(x, z);
        if (h == SurfaceSection.NO_HEIGHT) return 0;
        if (relief.spherical()) {
            if (h < -12) return 0x123e68;
            if (h < -1) return 0x24638a;
            if (h <= 2) return 0xbfa978;
            return h > 27 ? 0x77756b : 0x49773e;
        }
        if (h < 49) return 0x123e68;
        if (h < PlanetMap.SEA_LEVEL) return 0x24638a;
        if (h < 66) return 0xac9e6d;
        if (h < 110) return 0x426739;
        return h < 148 ? 0x77756b : 0xc2ced3;
    }
}
