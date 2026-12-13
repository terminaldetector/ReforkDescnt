package com.terminaldetector.drmd.client.sky;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LunarShaftPreviewTest {
    @Test void openingsNeverBecomeAClosedShell() {
        int[] faces = new int[512];
        assertEquals(0, LunarShaftPreview.scan((x,y,z) -> 0, true, true, faces));
        var count = LunarShaftPreview.scan((x,y,z) -> x == 5 && z != 3 && y != 4 ? 1 : 0, true, false, faces);
        // One x-facing strip per uncut row, one z-facing face per remaining y.
        assertEquals(15 * 15 + 15, count);
        for (int i = 0; i < count; i++) {
            assertEquals(5, faces[i] & 15);
            assertNotEquals(3, faces[i] >> 8 & 15);
            assertNotEquals(4, faces[i] >> 4 & 15);
        }
    }

    @Test void replaceOrBreakHidesTheOldGeometryImmediately() {
        int[] faces = new int[512];
        LunarShaftPreview.Material lining = (x,y,z) -> x == 14 && z == 9 && y == 6 ? 3 : 0;
        int count = LunarShaftPreview.scan(lining, false, true, faces);
        assertEquals(2, count);
        assertTrue(LunarShaftPreview.unchanged(lining, faces, count));
        assertFalse(LunarShaftPreview.unchanged((x,y,z) -> 0, faces, count));
        assertFalse(LunarShaftPreview.unchanged((x,y,z) -> 1, faces, count));
    }

    @Test void allQuadrantsStayWithinTheFaceBudgetAndPickTheInwardPlane() {
        int[] faces = new int[512];
        for (boolean east : new boolean[]{true,false}) for (boolean south : new boolean[]{true,false}) {
            int count = LunarShaftPreview.scan((x,y,z) -> 2, east, south, faces);
            assertEquals(512, count);
            for (int i = 0; i < count; i++) {
                int face = faces[i], axis = face >> 12 & 1;
                assertEquals(axis == 0 ? (east ? 0 : 15) : (south ? 0 : 15),
                        axis == 0 ? face & 15 : face >> 8 & 15);
                assertEquals((axis == 0 ? east : south) ? 0 : 1, face >> 13 & 1);
            }
        }
    }
}
