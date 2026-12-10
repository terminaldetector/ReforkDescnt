package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SurfaceStore;

import java.util.Arrays;

/** Keeps the current 32×32 tile at each detail level while a worker traverses the horizon rings. */
final class MeshSurfaceReader {
    private final SurfaceStore source;
    private final long[] keys = new long[SectionKey.MAX_LEVEL + 1];
    private final SurfaceSection[] sections = new SurfaceSection[keys.length];

    MeshSurfaceReader(SurfaceStore source) {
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

    short height(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        return section == null ? SurfaceSection.NO_HEIGHT
                : section.height(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
    }

    int colour(double worldX, double worldZ, int level) {
        int x = (int) Math.floor(worldX), z = (int) Math.floor(worldZ);
        SurfaceSection section = section(x, z, level);
        return section == null ? 0
                : section.colour(SectionKey.cellInSection(x, level), SectionKey.cellInSection(z, level));
    }
}
