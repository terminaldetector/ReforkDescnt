package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;
import static org.junit.jupiter.api.Assertions.*;

class SculptBrushTest {
    private static HybridMesh soil(long mask, boolean free) {
        var blocks = new HybridMesh.Block[27];
        Arrays.fill(blocks, free ? HybridMesh.Block.AIR : loam(-1L));
        blocks[13] = loam(mask);
        return new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
    }

    private static HybridMesh.Block loam(long mask) {
        return new HybridMesh.Block(mask, true, false, true, List.of(), HybridMesh.LogAxis.NONE, Relief.LOAM);
    }

    @Test void brushUsesTheWarpedVolumeRatherThanNominalGridCentres() {
        var corner = new SculptBrush(.125,.125,.125,.25);
        assertNotEquals(0L,corner.selection(soil(-1L,false),false) & 1L);
        assertEquals(0L,corner.selection(soil(-1L,true),false));
        var centre = new SculptBrush(.5,.5,.5,.25);
        assertEquals(8, Long.bitCount(centre.selection(soil(-1L,false),false)));
        // The next shell of 24 sites lies at 0.27556 on the rounded loam
        // surface. On the regular lattice its radius is sqrt(11)/8.
        assertEquals(8, Long.bitCount(centre.selection(soil(-1L,true),false)));
        var wider = new SculptBrush(.5,.5,.5,.30);
        assertEquals(32, Long.bitCount(wider.selection(soil(-1L,true),false)));
        assertEquals(8, Long.bitCount(wider.selection(soil(-1L,false),false)));
    }

    @Test void extremeReliefChangesTheCutInWorldCoordinates() {
        var floor = new HybridMesh.Block[27];
        Arrays.fill(floor, 0, 18, loam(-1L));
        Arrays.fill(floor, 18, 27, HybridMesh.Block.AIR);
        var flat = new HybridMesh(new HybridMesh.Neighbourhood(List.of(floor)));
        var extreme = new HybridMesh(new HybridMesh.Neighbourhood(List.of(floor), 0xffff));
        var pass = new SculptBrush(.5,1.1,.5,.30);
        assertEquals(4, Long.bitCount(pass.selection(flat,false)));
        assertEquals(0L, pass.selection(extreme,false));
        var lowered = new SculptBrush(.5,1.1-Relief.LOAM.depth(),.5,.30);
        assertEquals(pass.selection(flat,false),lowered.selection(extreme,false));
    }

    @Test void bothOwnersUseTheSameSphereAtAHighSectionSeam() {
        var mesh = soil(-1L,false);
        for (int axis = 0; axis < 3; axis++) {
            double[] centre = {.5,.5,.5};
            int seam = axis == 1 ? 523184 : -16;
            centre[axis] = (double)seam-(seam-1);
            long near = new SculptBrush(centre[0],centre[1],centre[2],.25).selection(mesh,false);
            centre[axis] = (double)seam-seam;
            long far = new SculptBrush(centre[0],centre[1],centre[2],.25).selection(mesh,false);
            assertEquals(4, Long.bitCount(near));
            assertEquals(4, Long.bitCount(far));
            int stride = axis == 0 ? 1 : axis == 1 ? 16 : 4;
            assertEquals(far << (3 * stride), near);
        }
    }

    @Test void restorationFillsOnlyMissingBitsAndCannotRecreateDestroyedBlocks() {
        var entire = new SculptBrush(.5,.5,.5,1.5);
        long damaged = 1L << MicroGrid.index(2,1,3) | 1L << 63;
        var volume = soil(damaged,true);
        assertEquals(damaged, entire.selection(volume,false));
        assertEquals(~damaged, entire.selection(volume,true));
        assertEquals(0, entire.selection(soil(0,true),true));
        assertEquals(0, entire.selection(soil(-1L,true),true));
        var before = new CellSnapshot(damaged, 3, 9);
        var restore = new EditRequest(before.nextOperation(),before.revision(),0,entire.selection(volume,true));
        var after = before.submit(restore);
        assertEquals(-1L,after.mask());
        assertSame(after,after.submit(restore));
    }

    @Test void boundsIncludeTheExtendedSurfaceButRejectUnboundedStrokes() {
        assertTrue(new SculptBrush(-.7,1.5,1.5,.25).reachesBlock());
        assertFalse(new SculptBrush(-.8,.5,.5,.25).reachesBlock());
        for (double r : new double[]{0,.249,1.51,Double.NaN,Double.POSITIVE_INFINITY})
            assertThrows(IllegalArgumentException.class, () -> new SculptBrush(0,0,0,r));
        assertThrows(IllegalArgumentException.class, () -> new SculptBrush(Double.NaN,0,0,.5));
    }
}
