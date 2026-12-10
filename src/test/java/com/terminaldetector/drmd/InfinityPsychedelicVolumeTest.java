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

	private static double[] cube(InfinityPsychedelicVolume volume, int x, int y, int z) {
		double[] densities = new double[4096];
		for (int at = 0; at < densities.length; at++) {
			densities[at] = volume.density(x * 16 + (at & 15), y * 16 + (at >> 4 & 15), z * 16 + (at >> 8));
		}
		return densities;
	}
}
