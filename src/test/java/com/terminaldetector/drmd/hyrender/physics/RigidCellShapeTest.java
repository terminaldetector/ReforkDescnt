package com.terminaldetector.drmd.hyrender.physics;

import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RigidCellShapeTest {
    @Test void parallelPostsMergeAcrossAllLayersDespiteMultipleRunsPerRow() {
        var posts = new RigidCellShape(MicroGrid.build((x,y,z) -> x == 0 || x == 3));
        assertEquals(2, posts.boxes().size());
        for (var b : posts.boxes()) {
            assertEquals(.25, b.volume());
            assertEquals(0, b.minY());
            assertEquals(1, b.maxY());
            assertEquals(0, b.minZ());
            assertEquals(1, b.maxZ());
        }
        assertNull(posts.raycast(.5, -2, .5, .5, 3, .5));
        var hit = posts.raycast(2, .5, .5, -2, .5, .5);
        assertEquals(new RigidCellShape.Hit(.25, 1, 0, 0, false), hit);
    }

    @Test void borePassesTwoAdjacentCellsButKeepsItsRim() {
        var wall = new RigidCellShape(MicroGrid.build((x,y,z) -> y == 0 || y == 3 || z == 0 || z == 3));
        assertEquals(4, wall.boxes().size());
        for (int x = -1; x <= 0; x++) {
            assertNull(wall.raycast(-2-x, .5, .5, 1-x, .5, .5));
            var rim = wall.raycast(-2-x, .875, .5, 1-x, .875, .5);
            assertEquals(new RigidCellShape.Hit((2+x)/3.0, -1, 0, 0, false), rim);
        }
        assertEquals(new RigidCellShape.Hit(.5, 0, -1, 0, false),
                wall.raycast(.5, .5, .5, .5, 1, .5));
        assertEquals(new RigidCellShape.Hit(.5, 0, 0, 1, false),
                wall.raycast(.5, .5, .5, .5, .5, 0));
        assertTrue(wall.raycast(.5, .9, .5, .5, 0, .5).inside());
    }

    @Test void seamHasOnlyOneOwnerAndACornerTouchDoesNotHit() {
        var corner = new RigidCellShape(MicroGrid.set(0, 3, 3, 3));
        assertNull(corner.raycast(1, -1, .9, 1, 2, .9));
        assertNull(corner.raycast(.5, 1, .9, 1, .5, .9));
        var next = new RigidCellShape(MicroGrid.set(0, 0, 3, 3));
        assertEquals(new RigidCellShape.Hit(1.75 / 3, 0, -1, 0, false),
                next.raycast(0, -1, .9, 0, 2, .9));
        assertNull(next.raycast(.1, .9, .9, .1, .9, .9));
        assertNull(next.raycast(.1, .9, .9, Double.NaN, 0, 0));
    }

    @Test void aLongSegmentCanStillFindTheLastRemainingQuarterCell() {
        for (int i = 0; i < MicroGrid.CELLS; i++) {
            var single = new RigidCellShape(1L << i);
            double x = (i & 3) * .25, y = (i >>> 4) * .25, z = ((i >>> 2) & 3) * .25;
            var hit = single.raycast(x + .125, 524288, z + .125, x + .125, -524288, z + .125);
            assertEquals(new RigidCellShape.Hit((524288 - y - .25) / 1048576, 0, 1, 0, false), hit);
        }
    }
}
