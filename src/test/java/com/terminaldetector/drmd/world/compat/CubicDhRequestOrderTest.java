package com.terminaldetector.drmd.world.compat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubicDhRequestOrderTest {
    private static long at(int detail, int x, int y, int z) {
        return 128L | detail | ((long)x & 0xfffff) << 8 | ((long)z & 0xfffff) << 28 | (long)y << 48;
    }

    @Test void decodesCubicSectionsIncludingNegativeCoordinates() {
        for (int detail = 7; detail <= 18; detail++) {
            assertTrue(CubicDhRequestOrder.surfaceBand(at(detail, -157, 0, -159)) >= 0);
            for (int y : new int[]{-32768, -1, 1, 32767})
                assertEquals(-1, CubicDhRequestOrder.surfaceBand(at(detail, -157, y, -159)));
            assertEquals(-1, CubicDhRequestOrder.surfaceBand(at(detail, -157, 0, -159) & ~128L));
        }
        assertEquals(-1, CubicDhRequestOrder.surfaceBand(at(6, 4, 0, -8)));
        assertEquals(-1, CubicDhRequestOrder.surfaceBand(at(19, 4, 0, -8)));
    }

    @Test void interleavesAcrossRetriesAndPreservesEveryOtherRequestInOrder() {
        var order = new CubicDhRequestOrder();
        var nearest = new ArrayList<Long>();
        for (int i = 0; i < 48; i++) nearest.add(at(6, i - 24, 14, -69));
        var sorted = new ArrayList<>(nearest);
        long fine = at(7, -14, 0, -30), medium = at(9, -3, 0, -7), coarse = at(11, 1, 0, -1);
        sorted.addAll(List.of(fine, medium, coarse));
        var retry = new ArrayList<>(sorted);
        order.interleave(sorted, 960);
        order.interleave(retry, 960);
        assertEquals(sorted, retry);
        assertEquals(medium, sorted.remove(0));
        assertEquals(coarse, sorted.remove(2));
        assertEquals(fine, sorted.remove(4));
        assertEquals(nearest, sorted);
        order.admitted();
        sorted.add(medium);
        order.interleave(sorted, 960);
        assertEquals(medium, sorted.remove(2));
        assertEquals(nearest, sorted);
    }

    @Test void selectionUsesProviderComparatorAndCannotStarveNormalWork() {
        var order = new CubicDhRequestOrder();
        Map<Long,Integer> waiting = new LinkedHashMap<>();
        waiting.put(at(6, 0, 14, 1), 0);
        waiting.put(at(9, 3, 0, 5), 21);
        waiting.put(at(9, 7, 0, 9), 17);
        waiting.put(at(11, 4, 0, -3), 50);
        waiting.put(at(7, 8, 0, -9), 9);
        for (int expected : new int[]{17,-1,-1,50,-1,-1,9,-1,-1,17}) {
            Integer picked = order.choose(waiting, 279, Map.Entry::getValue, Math::min);
            if (expected == -1) assertNull(picked);
            else assertEquals(expected, picked);
        }
        assertEquals(5, waiting.size());
    }

    @Test void leavesOtherLayersAndNonCubicWorldsToNativeOrdering() {
        for (int y : new int[]{-256000, -65, 2063, 10064, 523287}) {
            var order = new CubicDhRequestOrder();
            var waiting = Map.of(at(9, 0, 0, 0), 3);
            var list = new ArrayList<>(List.of(6L, at(9, 0, 0, 0)));
            order.interleave(list, y);
            assertEquals(6L, list.getFirst());
            assertNull(order.choose(waiting, y, Map.Entry::getValue, Math::min));
        }
        var order = new CubicDhRequestOrder();
        assertNull(order.choose(Map.of(7L, 1), 263, Map.Entry::getValue, Math::min));
    }
}
