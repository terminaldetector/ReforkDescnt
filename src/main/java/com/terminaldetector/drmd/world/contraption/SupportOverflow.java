package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import net.minecraft.util.math.BlockPos;
import java.util.BitSet;
import java.util.LinkedHashMap;

/** Dense cuts beyond the ready queue cost at most 512 bytes of bits per affected cube.
 * No vanilla position packing, tickets or references to a particular world. */
final class SupportOverflow {
    private final LinkedHashMap<D6ChunkPos, BitSet> sections = new LinkedHashMap<>();

    private static D6ChunkPos cube(BlockPos p) {
        return D6ChunkPos.ofBlock(p.getX(), p.getY(), p.getZ());
    }

    private static int index(BlockPos p) {
        return (p.getY() & 15) << 8 | (p.getZ() & 15) << 4 | (p.getX() & 15);
    }

    boolean isEmpty() { return sections.isEmpty(); }

    void add(BlockPos p) {
        sections.computeIfAbsent(cube(p), ignored -> new BitSet()).set(index(p));
    }

    void remove(BlockPos p) {
        if (sections.isEmpty()) return;
        var key = cube(p);
        var bits = sections.get(key);
        if (bits != null) {
            bits.clear(index(p));
            if (bits.isEmpty()) sections.remove(key);
        }
    }

    BlockPos removeFirst() {
        var entry = sections.firstEntry();
        var key = entry.getKey();
        var bits = entry.getValue();
        int i = bits.nextSetBit(0);
        bits.clear(i);
        if (bits.isEmpty()) sections.pollFirstEntry();
        return new BlockPos(key.minBlockX() + (i & 15), key.minBlockY() + (i >> 8),
                key.minBlockZ() + ((i >> 4) & 15));
    }
}
