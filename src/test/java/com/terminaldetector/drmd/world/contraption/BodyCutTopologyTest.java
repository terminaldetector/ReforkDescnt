package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.terminaldetector.drmd.world.micro.MicroGrid.FULL;
import static org.junit.jupiter.api.Assertions.*;

class BodyCutTopologyTest {
    private static final BlockPos AT = new BlockPos(-3, 7, -1);
    private static final long BOTTOM = 0xffffL, TOP = BOTTOM << 48;
    private static final long LEFT = 0x1111111111111111L, RIGHT = LEFT << 3;

    /** Equal masonry on all seams. No block registry, world or client bootstrap. */
    private static final class Grid implements BodyCutTopology.Grid {
        final Map<BlockPos, CellSnapshot[]> parts = new HashMap<>();
        BlockPos core;
        int reads;

        Grid put(BlockPos p, long mask) {
            parts.put(p, BodyCutTopology.islands(mask == FULL ? null : new CellSnapshot(mask, 2, 99)));
            return this;
        }
        @Override public CellSnapshot[] parts(BlockPos p) {
            reads++;
            return parts.getOrDefault(p, new CellSnapshot[0]);
        }
        @Override public boolean touching(BodyCutTopology.Part a, BodyCutTopology.Part b, Direction d) {
            return MasonryContact.bonded(a.mask(), b.mask(), d.getOffsetX(), d.getOffsetY(), d.getOffsetZ(), true);
        }
        @Override public boolean core(BlockPos p) { return p.equals(core); }
        List<Map<BlockPos,Long>> cut(long mask) {
            return BodyCutTopology.detached(this, AT, new CellSnapshot(mask, 3, 100));
        }
    }

    @Test void tunnelWithIntactSeamsDoesNotWalkTheHull() {
        var grid = new Grid().put(AT, FULL);
        for (int i = 1; i < 100; i++) grid.put(AT.south(i), FULL);
        long tunnel = MicroGrid.build((x,y,z) -> x == 0 || x == 3 || y == 0 || y == 3);
        assertTrue(grid.cut(tunnel).isEmpty());
        assertEquals(7, grid.reads, "only the target and six neighbours");
    }

    @Test void commonCellCanBelongToSeveralFragmentsWithoutDuplicatingVolume() {
        var grid = new Grid().put(AT, FULL);
        long pieces = BOTTOM | (1L << 32) | (1L << 35) | (1L << 63);
        var detached = grid.cut(pieces);
        assertEquals(List.of(Map.of(AT, 1L << 32), Map.of(AT, 1L << 35), Map.of(AT, 1L << 63)), detached);
        long combined = BOTTOM;
        for (var part : detached) {
            long bits = part.get(AT);
            assertEquals(0, bits & combined);
            combined |= bits;
        }
        assertEquals(pieces, combined);
    }

    @Test void lostOuterBondCanDetachTheEntireRemainderOfACell() {
        var grid = new Grid().put(AT, FULL).put(AT.up(), FULL);
        assertEquals(List.of(Map.of(AT, FULL ^ TOP)), grid.cut(FULL ^ TOP));
    }

    @Test void smallerSideWithControlCoreRetainsParentIdentity() {
        var grid = new Grid().put(AT, FULL).put(AT.down(), FULL).put(AT.up(), FULL).put(AT.up(2), FULL);
        assertEquals(List.of(Map.of(AT, BOTTOM, AT.down(), FULL)), grid.cut(BOTTOM | TOP));
        grid.core = AT.down();
        assertEquals(List.of(Map.of(AT, TOP, AT.up(), FULL, AT.up(2), FULL)), grid.cut(BOTTOM | TOP));
    }

    @Test void sideBeamCanReconnectTwoIslandsButASecondSplitCellCannot() {
        var grid = new Grid().put(AT, FULL).put(AT.west(), FULL);
        assertTrue(grid.cut(BOTTOM | TOP).isEmpty());
        grid.put(AT.west(), BOTTOM | TOP);
        assertEquals(List.of(Map.of(AT, TOP, AT.west(), TOP)), grid.cut(BOTTOM | TOP));
    }

    @Test void onlyNewlyDisconnectedSectionsBreakOff() {
        var grid = new Grid().put(AT, LEFT | RIGHT).put(AT.east(), FULL).put(AT.west(4), FULL);
        assertEquals(List.of(Map.of(AT, LEFT & BOTTOM)), grid.cut((LEFT | RIGHT) & ~(LEFT & (BOTTOM << 16))));
        assertEquals(List.of(Map.of(AT, LEFT & BOTTOM), Map.of(AT, RIGHT & BOTTOM)),
                grid.put(AT.east(), TOP).cut((LEFT | RIGHT) & ~(BOTTOM << 16)));
    }

    @Test void oldIslandsJoinedByACommonBeamShareOneSurvivor() {
        var grid = new Grid().put(AT, LEFT | RIGHT).put(AT.up(), FULL);
        assertEquals(List.of(Map.of(AT, LEFT & BOTTOM), Map.of(AT, RIGHT & BOTTOM)),
                grid.cut((LEFT | RIGHT) & ~(BOTTOM << 16)));
        // Completely removing both tops disconnects the beam from both remaining feet.
        assertEquals(List.of(Map.of(AT, LEFT & BOTTOM), Map.of(AT, RIGHT & BOTTOM)),
                grid.cut((LEFT | RIGHT) & BOTTOM));
    }

    @Test void preExistingGapsAreNotMaterialAndEmptyMasksUseWholeBlockRemoval() {
        var grid = new Grid().put(AT, LEFT);
        assertThrows(IllegalArgumentException.class, () -> grid.cut(LEFT | RIGHT));
        assertThrows(IllegalArgumentException.class, () -> grid.cut(0));
        assertTrue(grid.cut(LEFT).isEmpty());
    }
}
