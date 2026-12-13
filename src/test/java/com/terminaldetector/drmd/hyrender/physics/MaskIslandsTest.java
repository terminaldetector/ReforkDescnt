package com.terminaldetector.drmd.hyrender.physics;

import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class MaskIslandsTest {
    @Test void emptySolidAndSingleBitMasks() {
        assertArrayEquals(new long[0], MaskIslands.components(0));
        assertFalse(MaskIslands.isConnected(0));
        assertArrayEquals(new long[]{-1L}, MaskIslands.components(-1L));
        assertTrue(MaskIslands.isConnected(-1L));
        for (int i = 0; i < 64; i++) {
            long bit = 1L << i;
            assertArrayEquals(new long[]{bit}, MaskIslands.components(bit));
            assertTrue(MaskIslands.isConnected(bit));
        }
    }

    @Test void allVoxelPairsOnlyJoinAtFacesIncludingAcrossRowAndLayerBoundaries() {
        for (int a = 0; a < 64; a++) {
            for (int b = a + 1; b < 64; b++) {
                long mask = (1L << a) | (1L << b);
                int distance = Math.abs(a % 4 - b % 4) + Math.abs(a / 4 % 4 - b / 4 % 4)
                        + Math.abs(a / 16 - b / 16);
                assertEquals(distance == 1, MaskIslands.isConnected(mask));
                assertArrayEquals(distance == 1 ? new long[]{mask} : new long[]{1L << a, 1L << b},
                        MaskIslands.components(mask));
            }
        }
    }

    @Test void checkerboardAttainsTheMaximumAndUsesStableAscendingTieBreaks() {
        long even = MicroGrid.build((x, y, z) -> ((x + y + z) & 1) == 0);
        for (long mask : new long[]{even, ~even}) {
            long[] parts = MaskIslands.components(mask);
            assertEquals(32, parts.length);
            for (long part : parts) {
                assertEquals(Long.lowestOneBit(mask), part);
                mask ^= part;
            }
            assertEquals(0, mask);
        }
    }

    @Test void largestRemainsFirstAfterEveryCubeRotation() {
        long small = MicroGrid.build((x, y, z) -> x == 0 && y == 0 && z < 2);
        long medium = MicroGrid.build((x, y, z) -> x == 1 && y == 3);
        long large = MicroGrid.build((x, y, z) -> x == 3 || x == 2 && y == 0 && z == 3);
        // Cyclic permutations are even. Swapping two axes makes each one odd.
        for (int axis = 0; axis < 3; axis++) {
            for (int signs = 0; signs < 8; signs++) {
                long a = rotate(small, axis, signs);
                long b = rotate(medium, axis, signs);
                long c = rotate(large, axis, signs);
                assertArrayEquals(new long[]{c, b, a}, MaskIslands.components(a | b | c));
            }
        }
    }

    private static long rotate(long mask, int axis, int signs) {
        int step = (Integer.bitCount(signs) & 1) == 0 ? 1 : 2;
        return MicroGrid.build((x, y, z) -> {
            int[] p = {(signs & 1) == 0 ? x : 3 - x, (signs & 2) == 0 ? y : 3 - y,
                    (signs & 4) == 0 ? z : 3 - z};
            return MicroGrid.get(mask, p[axis], p[(axis + step) % 3], p[(axis + 2 * step) % 3]);
        });
    }

    @Test void sparseBalancedAndDenseMasksMatchIndependentCoordinateSearch() {
        Random random = new Random(0x3321aceL);
        for (int i = 0; i < 2048; i++) {
            long a = random.nextLong(), b = random.nextLong();
            check(a);
            check(a & b);
            check(a | b);
        }
    }

    private static final int[][] DIRECTIONS = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private static void check(long mask) {
        var parts = new ArrayList<Long>();
        int[] queue = new int[64];
        long remaining = mask;
        for (int i = 0; i < 64; i++) {
            if ((remaining & (1L << i)) == 0) continue;
            long part = 1L << i;
            remaining ^= part;
            queue[0] = i;
            int length = 1;
            for (int j = 0; j < length; j++) {
                int p = queue[j];
                for (int[] d : DIRECTIONS) {
                    int x = p % 4 + d[0], y = p / 16 + d[1], z = p / 4 % 4 + d[2];
                    if (!MicroGrid.get(remaining, x, y, z)) continue;
                    remaining = MicroGrid.clear(remaining, x, y, z);
                    part = MicroGrid.set(part, x, y, z);
                    queue[length++] = MicroGrid.index(x, y, z);
                }
            }
            parts.add(part);
        }
        parts.sort(Comparator.comparingInt(Long::bitCount).reversed());
        assertArrayEquals(parts.stream().mapToLong(Long::longValue).toArray(), MaskIslands.components(mask),
                () -> "mask " + Long.toHexString(mask));
        assertEquals(parts.size() == 1, MaskIslands.isConnected(mask));
    }
}
