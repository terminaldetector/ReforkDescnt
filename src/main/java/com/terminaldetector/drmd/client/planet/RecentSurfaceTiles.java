package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.LinkedHashMap;

/**
 * Short-lived, display-only projections for the gap between a ground edit and its parent packets.
 * One 32x32 packet resolves five levels. The last orbital level combines four such footprints
 * only when the worker can account for all four, including any removed surface peaks.
 * The server store and the measured L0 tiles are never overwritten by these projections.
 */
final class RecentSurfaceTiles {
    private static final int CAP = 96;
    static final int LEVELS = Integer.numberOfTrailingZeros(SurfaceSection.CELLS);
    private final LinkedHashMap<Long, Tile> recent = new LinkedHashMap<>();
    private long serial;

    long received(long key, SurfaceSection section) {
        recent.putLast(key, new Tile(key, ++serial, section));
        return recent.size() > CAP ? recent.pollFirstEntry().getKey() : Long.MIN_VALUE;
    }

    void remove(long key) { recent.remove(key); }

    void clear() {
        recent.clear();
        serial = 0;
    }

    /** The mesh worker owns its index. The client can immediately accept another update. */
    Snapshot snapshot() {
        return new Snapshot(new Long2ObjectOpenHashMap<>(recent));
    }

    static final class Snapshot {
        private final Long2ObjectOpenHashMap<Tile> tiles;
        // At most one composite per recently edited L0 tile, private to this mesh build.
        private final Long2ObjectOpenHashMap<SurfaceSection> orbital = new Long2ObjectOpenHashMap<>(0);
        private Snapshot(Long2ObjectOpenHashMap<Tile> tiles) { this.tiles = tiles; }

        SurfaceSection projected(int x, int z, int level) {
            Tile newest = null;
            for (int i = level; i >= Math.max(0, level - LEVELS); i--) {
                var tile = tiles.get(SectionKey.of(i, SectionKey.sectionOf(x, i), SectionKey.sectionOf(z, i)));
                if (tile != null && (newest == null || tile.serial > newest.serial)) newest = tile;
            }
            if (level == LEVELS + 1) {
                var merged = orbitalCell(x, z, newest);
                if (merged != null) return merged;
            }
            return newest == null ? null : newest.atLevel(level);
        }

        /** One L6 pixel covers four L0 sections. A previous L1..L5 survey can supply
         * unaffected siblings. An L6 peak alone cannot tell which sibling owned it. */
        private SurfaceSection orbitalCell(int x, int z, Tile baseline) {
            int px = SectionKey.sectionOf(x, 1), pz = SectionKey.sectionOf(z, 1);
            long footprint = SectionKey.of(1, px, pz);
            var cached = orbital.get(footprint);
            if (cached != null) return cached;

            boolean hasSiblings = baseline != null && SectionKey.level(baseline.key) <= LEVELS;
            int edited = 0;
            for (int i = 0; i < 4; i++) {
                var tile = tiles.get(SectionKey.of(0, 2*px + (i & 1), 2*pz + (i >> 1)));
                if (tile != null && (baseline == null || tile.serial > baseline.serial)) edited |= 1 << i;
                else if (!hasSiblings) return null;
            }
            if (edited == 0) return null;

            var siblings = new SurfaceSection();
            for (int i = 0; i < 4; i++) {
                // Absolute L0 section coordinates are also absolute L5 cell coordinates.
                int sx = 2*px + (i & 1), sz = 2*pz + (i >> 1);
                var source = (edited & (1 << i)) != 0 ? tiles.get(SectionKey.of(0,sx,sz)) : baseline;
                var cell = source.atLevel(LEVELS);
                int u = Math.floorMod(sx, SurfaceSection.CELLS), v = Math.floorMod(sz, SurfaceSection.CELLS);
                if (!cell.known(u,v)) continue; // a complete but empty child withdraws its old peak
                int height = cell.height(u,v);
                int drop = (int)((height - cell.surfaceY(u,v)) * 4);
                siblings.set(u, v, height, cell.colour(u,v), drop, cell.relief(u,v));
            }
            var result = new SurfaceSection();
            result.mipFrom(siblings, (2*px >> LEVELS) & 1, (2*pz >> LEVELS) & 1);
            orbital.put(footprint, result);
            return result;
        }
    }

    private static final class Tile {
        final long key;
        final long serial;
        private final SurfaceSection[] chain = new SurfaceSection[LEVELS + 1];

        Tile(long key, long serial, SurfaceSection section) {
            this.key = key;
            this.serial = serial;
            chain[0] = section;
        }

        // Called only when a worker enters this footprint, never per vertex or on packet arrival.
        synchronized SurfaceSection atLevel(int level) {
            int step = level - SectionKey.level(key);
            int x = SectionKey.sectionX(key), z = SectionKey.sectionZ(key);
            for (int i = 0; i < step; i++) {
                if (chain[i + 1] == null) {
                    var parent = new SurfaceSection();
                    parent.mipFrom(chain[i], (x >> i) & 1, (z >> i) & 1);
                    chain[i + 1] = parent;
                }
            }
            return chain[step];
        }
    }
}
