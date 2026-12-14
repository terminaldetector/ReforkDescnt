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

    @Test void transferHaloGroupsMatchTheExactCubicNeighbourhood() {
        var groups = new java.util.HashMap<Integer, java.util.List<Integer>>();
        var base = new BlockPos(-32,-500000,32);
        for (var p : BlockPos.iterate(base,base.add(15,15,15))) {
            int group = SupportCubes.haloClass(p);
            assertTrue(group >= 0 && group < 27);
            var required = java.util.List.of((p.getX()-1)>>4,(p.getX()+1)>>4,
                    (p.getY()-1)>>4,(p.getY()+1)>>4,(p.getZ()-1)>>4,(p.getZ()+1)>>4);
            assertEquals(required,groups.computeIfAbsent(group,ignored -> required));
        }
        assertEquals(27,groups.size());
        assertEquals(27,new java.util.HashSet<>(groups.values()).size());
    }

    @Test void largeCollapseSectionsLeaveRoomForBothDoorHalvesOrNeither() {
        int limit = SupportLossQueue.SECTION_CELLS;
        var fits = new SupportSection(limit);
        var over = new SupportSection(limit);
        for (int i=0; i<limit-2; i++) {
            var p = new BlockPos(i & 31, -510000, i >>> 5);
            assertTrue(fits.admit(p,null));
            assertTrue(over.admit(p,null));
        }
        var door = new BlockPos(31,-510000,31);
        assertTrue(over.admit(door.west(),null));
        assertFalse(over.admit(door,door.up()));
        assertFalse(over.admit(door.up(),door));
        assertTrue(fits.admit(door,door.up()));
        assertFalse(fits.admit(door.west(),null));
        assertTrue(fits.admit(door.up(),door));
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
