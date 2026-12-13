package com.terminaldetector.drmd.world.contraption;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SupportSectionTest {
    @Test void allThreeAxesUseInclusiveSizeAndNeverReopenAfterACut() {
        var base = new BlockPos(-292, 503287, -37);
        for (var axis : java.util.List.of(base.east().subtract(base),base.down().subtract(base),base.north().subtract(base))) {
            var section = new SupportSection();
            var cursor = base;
            for (int i = 0; i < 128; i++) {
                assertTrue(section.admit(cursor, null));
                cursor = cursor.add(axis);
            }
            assertFalse(section.admit(cursor, null));
            assertFalse(section.admit(base.south(), null));
        }
    }

    @Test void denseBodyHitsVolumeBeforeSpan() {
        var section = new SupportSection();
        for (int i = 0; i < 32768; i++)
            assertTrue(section.admit(new BlockPos(i & 31, i >>> 10, i >>> 5 & 31), null));
        assertFalse(section.admit(new BlockPos(32,0,0), null));
    }

    @Test void aDoorStraddlingTheLimitIsNeverCutInHalf() {
        var base = new BlockPos(0, -200000, 0);
        var inside = new SupportSection();
        assertTrue(inside.admit(base, null));
        assertTrue(inside.admit(base.up(126), base.up(127)));
        assertFalse(inside.admit(base.up(128), null));
        assertTrue(inside.admit(base.up(127), base.up(126)));

        var outside = new SupportSection();
        assertTrue(outside.admit(base, null));
        assertFalse(outside.admit(base.up(127), base.up(128)));
        assertFalse(outside.admit(base.up(128), base.up(127)));
    }
}
