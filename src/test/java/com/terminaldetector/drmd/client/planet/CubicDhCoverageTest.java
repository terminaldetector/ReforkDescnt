package com.terminaldetector.drmd.client.planet;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.client.planet.CubicDhCoverage.*;
import static org.junit.jupiter.api.Assertions.*;

class CubicDhCoverageTest {
    @Test void signedParentsKeepTheVerticalCapAndNeverMixColumns() {
        assertEquals(section(3, -3, -2, 1), parent(section(2, -5, -3, 3)));
        assertEquals(section(5, 0, 1, -1), parent(section(4, 0, 3, -1)));
        assertEquals(section(6, -1, -3, -1), parent(section(5, -1, -3, -1)));
        assertEquals(section(8, -262144, 32767, 262143), parent(section(7, -524288, 32767, 524287)));
    }

    @Test void coastSurvivesGoingFromOneToFiveKmWithoutPretendingItsParentIsComplete() {
        var saved = new LongOpenHashSet();
        for (int x=-1; x<=0; x++) for (int z=-1; z<=0; z++) saved.add(section(2,x,0,z));
        var view = plan(saved);
        for (long key : saved) {
            assertEquals(2, view.detail(key,2));
            assertEquals(2, view.detail(key,4));
            assertEquals(2, view.detail(parent(key),4));
            assertEquals(3, view.detail(parent(parent(key)),4));
            assertEquals(1, view.detail(parent(parent(key)),1));
        }
        // Unseen siblings reached by a forced split must be legal leaves, never invalid depths.
        assertEquals(2, view.detail(section(2,1,1,1),4));
        assertEquals(4, view.detail(section(4,3,0,2),4));
        assertEquals(4, view.detail(section(2,0,0,0) & ~128L,4));
        assertEquals(4, saved.size());
    }

    @Test void newlyStoredAncestorReplacesTheFineFallbackAndCloseRangeStillRefines() {
        long fine = section(2,0,0,0);
        long coarse = parent(parent(fine));
        var rows = new LongOpenHashSet(new long[]{fine});
        var previous = plan(rows);
        rows.add(coarse);
        var next = plan(rows);
        assertEquals(3, previous.detail(coarse,4));
        assertEquals(4, next.detail(coarse,4));
        assertEquals(1, next.detail(coarse,1));
        assertEquals(2, next.detail(parent(fine),3));
        assertEquals(4, plan(new LongOpenHashSet()).detail(coarse,4));
    }

    @Test void boundedWorkEvenWithManyIsolatedEntries() {
        var rows = new LongOpenHashSet();
        for (int i=0; i<2000; i++) rows.add(section(0, i*4, i, -i));
        var view = plan(rows);
        assertEquals(MAX_SPLITS,view.size());
        for (long row : rows) assertTrue(view.detail(row,7)>=0);
    }
}
