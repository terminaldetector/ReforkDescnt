package com.terminaldetector.drmd.world.micro;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MicroStoreTest {
    @Test void equalPackedHeightsStayIndependentAcrossSaveRepairAndRemoval() {
        var store = new MicroStore();
        var cursor = new BlockPos.Mutable();
        int[] heights = {-4096, -2049, -2048, 0, 2047, 2048, 4096, 4097, 79_968, 523_287};
        for (int y : heights) store.set(cursor.set(-31, y, 17), maskAt(y));
        cursor.set(0, 0, 0);
        assertEquals(heights.length, store.size());
        var loaded = MicroStore.fromNbt(store.writeNbt(new NbtCompound(), null), null);
        for (int y : heights) {
            var pos = new BlockPos(-31, y, 17);
            assertEquals(maskAt(y), loaded.mask(pos));
            assertFalse(loaded.isDamaged(pos.east()));
            assertFalse(loaded.isDamaged(pos.north()));
        }
        var high = new BlockPos(-31, 4096, 17);
        loaded.clear(high);
        assertEquals(MicroGrid.FULL, loaded.mask(high));
        assertEquals(maskAt(0), loaded.mask(high.down(4096)));
        assertEquals(maskAt(4097), loaded.mask(high.up()));
        loaded.set(high.up(), MicroGrid.EMPTY);
        loaded.set(high.down(4096), MicroGrid.FULL);
        assertEquals(heights.length - 3, loaded.size());
    }

    private static long maskAt(int y) {
        return 0x8765_4321_0000_0000L | Integer.toUnsignedLong(y);
    }

    @Test void legacyUsesWorldPackingAndNeverReplicatesAScarAtOtherAltitudes() {
        var original = new BlockPos(-48, -37, 6);
        var tag = new NbtCompound();
        tag.putLongArray("masks", new long[]{
                original.asLong(), 4, original.east().asLong(), MicroGrid.EMPTY,
                original.up().asLong(), MicroGrid.FULL, original.asLong(), 8, 111
        });
        var loaded = MicroStore.fromNbt(tag, null);
        assertEquals(1, loaded.size());
        assertEquals(8L, loaded.mask(original));
        assertFalse(loaded.isDamaged(original.up(4096)));
        loaded.set(original.up(4096), maskAt(4096));
        loaded.writeNbt(tag, null);
        assertFalse(tag.contains("masks"));
        var restored = MicroStore.fromNbt(tag, null);
        assertEquals(8L, restored.mask(original));
        assertEquals(maskAt(4096), restored.mask(original.up(4096)));
    }

    @Test void stalePackedEntriesAndIncompleteNewRecordsAreIgnored() {
        var tag = new NbtCompound();
        tag.putLongArray("masks", new long[]{0, 1});
        tag.putIntArray("masksXYZ", new int[]{
                4, 523_287, -2, 0, -1, 2, 0, 3, 0, 0, 3, 0, 2, -1, -1, 5, 7, 8, -2
        });
        var loaded = MicroStore.fromNbt(tag, null);
        assertEquals(1, loaded.size());
        assertEquals(0xffff_ffffL, loaded.mask(new BlockPos(4, 523_287, -2)));
        assertFalse(loaded.isDamaged(BlockPos.ORIGIN));
    }

    @Test void capAppliesAtLoadAndDuringPlayButEditsStillWork() {
        int cap = MicroStore.MAX_ENTRIES;
        var tag = new NbtCompound();
        int[] records = new int[(cap + 1) * 5];
        for (int i = 0; i <= cap; i++) {
            records[i * 5 + 1] = i;
            records[i * 5 + 4] = i + 1;
        }
        tag.putIntArray("masksXYZ", records);
        var store = MicroStore.fromNbt(tag, null);
        assertEquals(cap, store.size());
        assertEquals(cap, store.mask(new BlockPos(0, cap - 1, 0)));
        var extra = new BlockPos(0, cap, 0);
        assertFalse(store.isDamaged(extra));
        store.set(extra, 88);
        assertFalse(store.isDamaged(extra));
        store.set(BlockPos.ORIGIN, 77);
        assertEquals(77L, store.mask(BlockPos.ORIGIN));
        store.clear(BlockPos.ORIGIN);
        store.set(extra, 99);
        assertEquals(99L, store.mask(extra));
        assertEquals(cap, store.size());
    }
}
