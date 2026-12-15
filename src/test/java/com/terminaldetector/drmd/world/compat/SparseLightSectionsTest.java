package com.terminaldetector.drmd.world.compat;

import org.junit.jupiter.api.Test;
import java.util.BitSet;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SparseLightSectionsTest {
    @Test void sparseAndOverlappingMasksPreserveVanillaOrderAndHeightLimit() {
        var random = new Random(198);
        for (int height : new int[]{26, 257, 64_708}) {
            var first = new BitSet();
            var second = new BitSet();
            check(height, first, second);
            first.set(0);
            first.set(height - 1);
            second.set(height - 1);
            second.set(height + 3);
            for (int i = 0; i < 80; i++) {
                (i % 2 == 0 ? first : second).set(random.nextInt(height));
            }
            check(height, first, second);
            check(height, second, first);
            check(height, first, first);
            check(height, second, new BitSet());
            check(height, null, first);
            check(height, second, null);
        }
    }

    private static void check(int height, BitSet a, BitSet b) {
        int actual = SparseLightSections.next(0, a, b);
        for (int i = 0; i < height; i++) {
            if (a != null && b != null && !a.get(i) && !b.get(i)) continue;
            assertEquals(i, actual);
            actual = SparseLightSections.next(i + 1, a, b);
        }
        assertEquals(height, Math.min(actual, height));
    }
}
