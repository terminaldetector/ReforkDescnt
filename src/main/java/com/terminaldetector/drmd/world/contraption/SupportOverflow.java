package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import net.minecraft.util.math.BlockPos;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import java.util.function.Predicate;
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

    void clear() { sections.clear(); }

    boolean contains(BlockPos p) {
        if (sections.isEmpty()) return false;
        var bits = sections.get(cube(p));
        return bits != null && bits.get(index(p));
    }

    void removeAll(SupportOverflow visited) {
        if (sections.isEmpty()) return;
        visited.sections.forEach((key, drop) -> {
            var bits = sections.get(key);
            if (bits != null) {
                bits.andNot(drop);
                if (bits.isEmpty()) sections.remove(key);
            }
        });
    }

    boolean allLoaded(Predicate<D6ChunkPos> loaded) {
        for (var key : sections.keySet()) if (!loaded.test(key)) return false;
        return true;
    }

    /** Save independent explicit XYZ sections. Neither HUGE nor vanilla packing can
     * truncate a height here. The pending coordinates confer no right to remove cells. */
    NbtList snapshot() {
        var list = new NbtList();
        sections.forEach((key, bits) -> {
            var tag = new NbtCompound();
            tag.putInt("x", key.x());
            tag.putInt("y", key.y());
            tag.putInt("z", key.z());
            tag.putLongArray("pending", bits.toLongArray());
            list.add(tag);
        });
        return list;
    }

    void restore(NbtList entries) {
        for (int i=0; i<entries.size(); i++) {
            var t = entries.getCompound(i);
            if (!coordinate(t,"x") || !coordinate(t,"y") || !coordinate(t,"z")) continue;
            var words = t.getLongArray("pending");
            if (words.length == 0 || words.length > 64) continue;
            var bits = BitSet.valueOf(words);
            if (bits.isEmpty()) continue;
            var key = new D6ChunkPos(t.getInt("x"), t.getInt("y"), t.getInt("z"));
            sections.computeIfAbsent(key, ignored -> new BitSet()).or(bits);
        }
    }

    private static boolean coordinate(NbtCompound t, String key) {
        return t.contains(key, net.minecraft.nbt.NbtElement.INT_TYPE)
                && t.getInt(key) >= (Integer.MIN_VALUE >> 4) && t.getInt(key) <= (Integer.MAX_VALUE >> 4);
    }

    void add(BlockPos p) {
        sections.computeIfAbsent(cube(p), ignored -> new BitSet()).set(index(p));
    }

    /** A still-unloaded first cell must not reclaim the head of the same
     * page on every retry while later loaded pages wait indefinitely. */
    void retryLast(BlockPos p) {
        var key = cube(p);
        var bits = sections.get(key);
        if (bits == null) bits = new BitSet();
        bits.set(index(p));
        sections.putLast(key,bits);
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

    /** Move pending work back to the ordinary queue if a cached proof expires.
     * Do not materialize the coordinates of a whole building to do that. */
    void drainInto(SupportOverflow target) {
        if (this == target) return;
        sections.forEach((key,bits) -> {
            var prior = target.sections.putIfAbsent(key,bits);
            if (prior != null) prior.or(bits);
        });
        sections.clear();
    }

    BlockPos first() {
        var entry = sections.firstEntry();
        var key = entry.getKey();
        int i = entry.getValue().nextSetBit(0);
        return new BlockPos(key.minBlockX() + (i & 15), key.minBlockY() + (i >> 8),
                key.minBlockZ() + ((i >> 4) & 15));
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
