package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HorizonPatchTest {
    @Test void aCraterOnASignedBoundaryReusesDistantPagesAndMatchesAFullBuild() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.apply(42, List.of(), List.of());
            var tile = new SurfaceSection();
            long key = SectionKey.of(0, -1, 0);
            tile.set(31, 0, 91, 0x778855);
            state.acceptSection(key, tile.toBytes());
            var a = PlanetSurfaceMesh.build(42,-.25,1400,3,0,550,Set.of(),List.of(),true);
            assertTrue(state.touchesMesh(a, key));
            assertFalse(state.touchesMesh(a, SectionKey.of(0, 200, -200)));
            tile.set(31, 0, 83, 0x556644, 2, 0x0200_0100_0200_0000L);
            state.acceptSection(key, tile.toBytes());
            var b = PlanetSurfaceMesh.build(42,-.25,1400,3,0,550,Set.of(),List.of(),true,a,new long[]{key});
            var full = PlanetSurfaceMesh.build(42,-.25,1400,3,0,550,Set.of(),List.of(),true);
            assertEquals(a.quads + 8, b.quads);
            assertNotSame(a.patches.getFirst().stamp(), b.patches.getFirst().stamp());
            assertSame(a.patches.getLast().stamp(), b.patches.getLast().stamp());
            assertArrayEquals(full.positions,b.positions);
            assertArrayEquals(full.colours,b.colours);
            assertArrayEquals(full.orbitalMasks,b.orbitalMasks);
        } finally { state.clear(); }
    }

    @Test void aChangedBudgetCanRestoreDetailSkippedAfterACompactPeak() {
        var bounds = new HorizonGrid.Bounds(-128,-128,128,128);
        var patch = new HorizonPatch(bounds,null,16,32,0,5,3,5,new HorizonPageBounds[0]);
        assertTrue(patch.reusable(bounds,null,16,32,8,new long[0]));
        assertFalse(patch.reusable(bounds,null,16,32,11,new long[0]),
                "three returned faces allow the full eight-face refinement after the peak");
    }

    @Test void pageBoundsRespectRingOffsetAndPartialTailDuringCameraDrift() {
        int tail = HorizonPageBounds.PAGE_QUADS + 1;
        var vertices = new float[(tail + 1) * 12];
        vertices[0] = 50000; // belongs to the preceding ring
        for (int i = tail * 12; i < vertices.length; i += 3) {
            vertices[i] = -7000;
            vertices[i + 1] = -80000;
            vertices[i + 2] = 7000;
        }
        var pages = HorizonPageBounds.split(vertices, 1, tail + 1);
        assertEquals(2, pages.length);
        assertEquals(0f, pages[0].maxX());
        assertEquals(-7000f, pages[1].minX());
        assertFalse(pages[1].insideField(0, 0));
        assertTrue(pages[1].insideField(7000, 0)); // altitude does not shrink the horizontal footprint
        assertEquals(0, HorizonPageBounds.split(vertices, 1, 1).length);
    }

    @Test void compressedPagesUseSidePlanesAndTheCurrentCameraInsteadOfTheFarClip() {
        Matrix4f p = new Matrix4f().perspective((float)Math.toRadians(90),1,.05f,256);
        var patch = new HorizonPageBounds(-40,-10,-7100,40,10,-7000);
        assertTrue(patch.visible(p,0,0,0,50,180));
        assertFalse(patch.visible(p,0,0,8000,50,180));
        assertFalse(patch.visible(p,7800,0,0,50,180));
        assertTrue(patch.visible(p,7100,0,0,50,180));
        assertTrue(patch.visible(p.rotateY((float)Math.PI),0,0,8000,50,180));
    }
}
