package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class RigidCellFacesTest {
    private static List<HybridMesh.Face> canonical(long mask) {
        var blocks = new ArrayList<>(Collections.nCopies(27, HybridMesh.Block.AIR));
        blocks.set(13, new HybridMesh.Block(mask, false, true, true, List.of(), HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE, true));
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks)).faces();
    }

    @Test void everyPossibleMergedRectangleMatchesCanonicalGeometryAfterEviction() {
        var cache = new RigidCellFaces(3);
        // Every axis-aligned cuboid in a quarter grid. Collectively these occupy every
        // possible slice and rectangular footprint, including all six exterior faces.
        for (int x = 0; x < 4; x++) for (int xx = x; xx < 4; xx++)
            for (int y = 0; y < 4; y++) for (int yy = y; yy < 4; yy++)
                for (int z = 0; z < 4; z++) for (int zz = z; zz < 4; zz++) {
                    long mask = 0;
                    for (int a = x; a <= xx; a++) for (int b = y; b <= yy; b++)
                        for (int c = z; c <= zz; c++) mask |= 1L << (16 * b + 4 * c + a);
                    assertEquals(canonical(mask), cache.borrow(mask));
                }
        var random = new Random(37);
        for (int i = 0; i < 512; i++) {
            long mask = random.nextLong();
            assertEquals(canonical(mask), cache.borrow(mask));
        }
    }

    @Test void cutSurfaceKeepsTheFinishOnlyOnTheOriginalSixPlanes() {
        var cache = new RigidCellFaces(2);
        for (int y=0; y<4; y++) for (int z=0; z<4; z++) for (int x=0; x<4; x++) {
            var faces = cache.borrow(1L << (16*y+4*z+x));
            assertEquals(6, faces.size());
            boolean[] exterior = {y==0, y==3, z==0, z==3, x==0, x==3};
            for (var face : faces) assertEquals(!exterior[face.direction()], CutSurface.interior(face));
        }
    }

    @Test void checkerboardFitsAndReusesAllRectanglesAfterEviction() {
        var cache = new RigidCellFaces(1);
        long mask = MicroGrid.build((x,y,z) -> ((x+y+z) & 1) == 0);
        var first = cache.borrow(mask);
        var saved = List.copyOf(first);
        assertEquals(192, saved.size());
        assertEquals(canonical(mask), first);
        assertTrue(cache.borrow(0).isEmpty());
        assertEquals(canonical(~mask), cache.borrow(~mask));
        var again = cache.borrow(mask);
        assertSame(first, again);
        for (int i = 0; i < saved.size(); i++) assertSame(saved.get(i), again.get(i));
    }
}
