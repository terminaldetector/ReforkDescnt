package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.LinkedHashMap;

/**
 * Short-lived, display-only projections for the gap between a ground edit and its parent packets.
 * A complete 32x32 packet can resolve exactly five coarser levels inside its footprint. Stop there:
 * composing the next one would need data from three other sections, which may not have arrived.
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
        private Snapshot(Long2ObjectOpenHashMap<Tile> tiles) { this.tiles = tiles; }

        SurfaceSection projected(int x, int z, int level) {
            Tile newest = null;
            for (int i = level; i >= Math.max(0, level - LEVELS); i--) {
                var tile = tiles.get(SectionKey.of(i, SectionKey.sectionOf(x, i), SectionKey.sectionOf(z, i)));
                if (tile != null && (newest == null || tile.serial > newest.serial)) newest = tile;
            }
            return newest == null ? null : newest.atLevel(level);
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
