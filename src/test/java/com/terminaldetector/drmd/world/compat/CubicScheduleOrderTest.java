package com.terminaldetector.drmd.world.compat;

import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class CubicScheduleOrderTest {
    @Test void exactlyMatchesProviderSortIncludingTiesAndInvisibleCandidates() {
        var grouping = new CubicScheduleOrder();
        var random = new Random(128);
        for (int n : new int[]{256, 4096, 511, 4095, 1024}) {
            long[] words = new long[4096];
            Arrays.fill(words, Long.MIN_VALUE);
            for (int i = 0; i < n; i++) {
                int priority = i % 31 == 0 ? Integer.MAX_VALUE : random.nextInt(255);
                words[i] = ((long) priority << 32) | i;
            }
            var expected = words.clone();
            Arrays.sort(expected, 0, n);
            assertTrue(grouping.group(words, 0, n));
            assertArrayEquals(expected, words);
        }
    }

    @Test void unknownInputRetainsOriginalDataForNativeSort() {
        var grouping = new CubicScheduleOrder();
        var words = new long[4097];
        Arrays.setAll(words, i -> ((long) (i % 31) << 32) | i);
        for (long unknown : new long[]{-1, 1, 256L << 32 | 333, (long)Integer.MIN_VALUE << 32 | 333}) {
            words[333] = unknown;
            var before = words.clone();
            assertFalse(grouping.group(words, 0, 4096));
            assertFalse(grouping.group(words, 0, 4097));
            assertFalse(grouping.group(words, 4, 4096));
            assertFalse(grouping.group(words, 0, 220));
            assertArrayEquals(before, words);
        }
    }
}
