package com.terminaldetector.drmd.world.compat;

import net.minecraft.util.math.ChunkSectionPos;
import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SkySectionIndexTest {
    @Test void sparseVerticalGapMatchesVanillaLoopThroughLoadsAndRemovals() {
        var levels = new HashSet<Integer>();
        var index = new SkySectionIndex();
        var random = new Random(514);
        index.add(ChunkSectionPos.asLong(-42, -2, 1));
        for (int i=0; i<500; i++) {
            int y = random.nextInt(-60, 55);
            long pos = ChunkSectionPos.asLong(-42, y, 0);
            if (random.nextBoolean()) {
                levels.add(y);
                index.add(pos);
            } else {
                levels.remove(y);
                index.remove(pos);
            }
            int start = random.nextInt(-60, 55);
            int min = start - random.nextInt(120);
            int gap = 0;
            while (start-gap-1 >= min && !levels.contains(start-gap-1)) gap++;
            assertEquals(gap, index.gap(-42,start,0,min));
        }
        assertEquals(0,index.gap(-42,-1,1,-32_000));
        assertEquals(64_705,index.gap(0,32_705,0,-32_000));
        index.remove(ChunkSectionPos.asLong(-42,-2,1));
        assertEquals(31_999,index.gap(-42,-1,1,-32_000));
    }
}
