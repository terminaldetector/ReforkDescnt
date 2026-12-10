package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ContinuumEndTerrainTest {
	@Test
	void terrainBeginsBesideTheOpenLaunchPath() {
		assertTrue(ContinuumEndTerrain.density(8, 2056, -40) < 0);
		assertTrue(ContinuumEndTerrain.density(8, 2072, -40) > 0);
		for (int y = 2064; y <= 2160; y += 8) {
			for (int x = 4; x <= 12; x += 4) {
				for (int z = 4; z <= 12; z += 4) {
					assertTrue(ContinuumEndTerrain.density(x, y, z) < 0);
				}
			}
		}
	}

	@Test
	void samplerKeepsTheApproachDoorChamberAndHull() {
		// Native density interpolation samples Y every 8 blocks and X/Z every 4.
		for (int z = 8; z >= -40; z -= 4) {
			assertTrue(ContinuumEndTerrain.density(8, 2128, z) < 0, "approach blocked at Z=" + z);
		}
		assertTrue(ContinuumEndTerrain.density(8, 2112, -40) > 0);
		assertTrue(ContinuumEndTerrain.density(8, 2144, -40) > 0);
		assertTrue(ContinuumEndTerrain.density(24, 2128, -40) > 0);
	}
}
