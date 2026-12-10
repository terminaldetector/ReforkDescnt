package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.psychedelic.InfinityPsychedelicVolume;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InfinityPsychedelicVolumeTest {
	@Test
	void dockOpensIntoAWideGalleryAcrossBothTransitions() {
		for (long seed : new long[]{0L, 18123L, Long.MIN_VALUE}) {
			var volume = new InfinityPsychedelicVolume(seed);
			int floor = InfinityPsychedelicVolume.DOCK_FLOOR_Y;
			int passage = InfinityPsychedelicVolume.PASSAGE_Y;
			assertTrue(volume.density(0, floor, 0) > 0);
			assertTrue(volume.density(8, 63, 8) > 0, "deck under the native startup fallback");
			assertTrue(volume.density(8, 56, 8) > 0.390625, "preliminary surface probe recognizes the deck");
			for (int y = floor + 1; y <= passage + 8; y++) {
				assertTrue(volume.density(8, y, 8) < 0, "dock shaft obstructed at Y=" + y);
			}
			for (int x = -5500; x <= 5500; x += 4) {
				for (int y = passage - 8; y <= passage + 8; y += 8) {
					for (int z = -8; z <= 8; z += 8) {
						assertTrue(volume.density(x, y, z) < -0.5,
								"gallery obstructed at seed=" + seed + " " + x + " " + y + " " + z);
					}
				}
			}
		}
	}

	@Test
	void mengerRegionHasRealWallsAndHolesAlongAllThreeAxes() {
		var volume = new InfinityPsychedelicVolume(18123L);
		int x = 2304;
		int y = InfinityPsychedelicVolume.PASSAGE_Y;
		assertTrue(volume.density(x, y + 196, 196) > 0.2, "retained Menger strut");
		assertTrue(volume.density(x, y, 196) < 0, "Z-axis opening");
		assertTrue(volume.density(x, y + 196, 0) < 0, "Y-axis opening");
		assertTrue(volume.density(x, y, 0) < 0, "X-axis opening");
		assertTrue(volume.density(x, y + 160, 160) < 0, "third-level opening through that strut");
	}

	@Test
	void adjacentCubesAreOrderIndependentAndSeededAtWorldCoordinates() {
		var first = new InfinityPsychedelicVolume(18123L);
		var second = new InfinityPsychedelicVolume(18123L);
		double[] left = cube(first, 39, 10, -4);
		double[] right = cube(first, 40, 10, -4);
		assertArrayEquals(right, cube(second, 40, 10, -4));
		assertArrayEquals(left, cube(second, 39, 10, -4));
		var changedSeed = new InfinityPsychedelicVolume(18124L);
		boolean changed = false;
		for (int x = 48; x <= 80; x++) {
			changed |= first.density(x, 152, 48) != changedSeed.density(x, 152, 48);
		}
		assertTrue(changed, "seed changes the authored cubic geometry");
		for (int y : new int[]{-16_384, 16_383}) {
			double sample = first.density(-8_000_000, y, 8_000_000);
			assertTrue(sample >= -1.0 && sample <= 1.0);
		}
	}

    @Test
    void newOuterProvincesKeepTheTransitGalleryAndChangeThePlayableVolume() {
        var original = new InfinityPsychedelicVolume(18123L);
        var expanded = new InfinityPsychedelicVolume(18123L, true);
        int passage = InfinityPsychedelicVolume.PASSAGE_Y;
        for (int x = 0; x < 15_000; x += 8) {
            assertTrue(expanded.density(x, passage + 6, 8) < -.5, "blocked corridor at " + x);
            if (x < 6100) org.junit.jupiter.api.Assertions.assertEquals(
                    original.density(x, passage + 118, 108), expanded.density(x, passage + 118, 108));
        }
        for (int center : new int[]{7680, 11520}) {
            int solid = 0, voids = 0, changed = 0;
            for (int x = center - 350; x <= center + 350; x += 20) {
                for (int y = -300; y <= 300; y += 20) {
                    for (int z = -300; z <= 300; z += 20) {
                        double sample = expanded.density(x, passage + y, z);
                        if (sample > 0) solid++;
                        else voids++;
                        if (Math.signum(sample) != Math.signum(original.density(x, passage+y, z))) changed++;
                    }
                }
            }
            assertTrue(solid > 200 && voids > 200 && changed > 200, "geometry at " + center);
        }
    }

	private static double[] cube(InfinityPsychedelicVolume volume, int x, int y, int z) {
		double[] densities = new double[4096];
		for (int at = 0; at < densities.length; at++) {
			densities[at] = volume.density(x * 16 + (at & 15), y * 16 + (at >> 4 & 15), z * 16 + (at >> 8));
		}
		return densities;
	}
}
