package com.terminaldetector.drmd.world.compat;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeForcedColumnsTest {
    @Test void heightsSurviveRestartWithoutWrappingOrTransposingCoordinates() {
        var heights = new NativeForcedColumns.Heights();
        long high = ChunkPos.toLong(-17, 11), low = ChunkPos.toLong(11, -17);
        heights.put(high, 523287 >> 4);
        heights.put(low, -5001 >> 4);
        var saved = heights.writeNbt(new NbtCompound(), null);
        var copy = NativeForcedColumns.Heights.read(saved, null);
        assertEquals(heights.sections, copy.sections);
        copy.remove(high);
        var restored = NativeForcedColumns.Heights.read(copy.writeNbt(new NbtCompound(), null), null);
        assertEquals(1, restored.sections.size());
        assertEquals(-313, restored.sections.get(low));
        assertFalse(restored.sections.containsKey(high));
    }

    @Test void onlyTheSelectedVerticalBandAndItsNeighboursAreHeld() {
        long key = ChunkPos.toLong(-19, 27);
        var range = NativeForcedColumns.plan(key, 5001 >> 4, -256000, 523296);
        assertEquals(-19, range.x());
        assertEquals(27, range.z());
        assertEquals(311, range.minY());
        assertEquals(313, range.maxY());
        var lower = NativeForcedColumns.plan(key, Integer.MIN_VALUE, -256000, 523296);
        assertEquals(-16000, lower.minY());
        assertEquals(-15999, lower.maxY());
        var upper = NativeForcedColumns.plan(key, Integer.MAX_VALUE, -256000, 523296);
        assertEquals(32704, upper.minY());
        assertEquals(32705, upper.maxY());
    }
}
