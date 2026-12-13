package com.terminaldetector.drmd.world.compat;

import it.unimi.dsi.fastutil.ints.IntAVLTreeSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.math.ChunkSectionPos;

/** A light-engine-local index of resident skylight arrays. No world reads or chunk tickets. */
public final class SkySectionIndex {
    private final Long2ObjectOpenHashMap<IntAVLTreeSet> byColumn = new Long2ObjectOpenHashMap<>();

    public void add(long section) {
        byColumn.computeIfAbsent(ChunkSectionPos.withZeroY(section), key -> new IntAVLTreeSet())
                .add(ChunkSectionPos.unpackY(section));
    }

    public void remove(long section) {
        long column = ChunkSectionPos.withZeroY(section);
        var levels = byColumn.get(column);
        if (levels != null && levels.remove(ChunkSectionPos.unpackY(section)) && levels.isEmpty())
            byColumn.remove(column);
    }

    /** Number of missing sections immediately below start, down to and including min. */
    public int gap(int x, int start, int z, int min) {
        if (start <= min) return 0;
        var levels = byColumn.get(ChunkSectionPos.asLong(x, 0, z));
        if (levels == null || levels.firstInt() >= start) return start - min;
        // fastutil positions the iterator after the supplied key, so previous is <= start-1.
        var cursor = levels.iterator(start - 1);
        return start - Math.max(min, cursor.previousInt() + 1);
    }

    public interface Access {
        SkySectionIndex drmd$skyColumns();
        int drmd$skyMinimum();
    }
}
