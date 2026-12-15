package com.terminaldetector.drmd.client.config;

import com.terminaldetector.drmd.client.hud.FlightPalette;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DescentConfigSaveTest {
	@TempDir
	Path folder;

	@Test
	void cockpitPaletteAndScaleRoundTripWithoutChangingOtherSettings() throws Exception {
		Path previous = folder.resolve("before.properties");
		Path config = folder.resolve("pilot.properties");
		DescentConfig.save(previous);
		try {
			Files.writeString(config, "flight=test\nhudScale=NaN\nhudPrimary=invalid\nhudAlert=000000\n");
			DescentConfig.reload(config);
			assertEquals(.75f, DescentConfig.hudScale);
			assertEquals(FlightPalette.preset(0, 0), DescentConfig.hudPrimary);
			assertEquals(0xff000000, FlightPalette.current().alert());
			DescentConfig.hudPrimary = 0x0077aa;
			DescentConfig.hudSecondary = 0xdeadbe;
			DescentConfig.hudText = 0xeeddff;
			DescentConfig.hudAlert = 0xff1234;
			DescentConfig.hudScale = .67f;
			DescentConfig.save(config);
			var stored = new Properties();
			try (var stream = Files.newInputStream(config)) { stored.load(stream); }
			assertEquals("test", stored.getProperty("flight"));
			assertEquals("0077AA", stored.getProperty("hudPrimary"));
			DescentConfig.reload(folder.resolve("missing.properties"));
			assertEquals(FlightPalette.preset(0, 0), DescentConfig.hudPrimary);
			DescentConfig.reload(config);
			var palette = FlightPalette.current();
			assertEquals(0xff0077aa, palette.primary());
			assertEquals(0xffdeadbe, palette.secondary());
			assertEquals(0xffeeddff, palette.text());
			assertEquals(0xffff1234, palette.alert());
			assertEquals(.67f, DescentConfig.hudScale);
		} finally {
			DescentConfig.reload(previous);
		}
	}

	@Test
	void directVoxelsAreOptInAndLimitsSurviveReload() throws Exception {
		Path config = folder.resolve("drmd.properties");
		Path previous = folder.resolve("previous.properties");
		DescentConfig.save(previous);
		try {
			Files.writeString(config, "hybridRender=false\nvoxelDirect=true\nvoxelDirectRange=200\n"
					+ "voxelPageBudget=0\nvoxelCachePages=65536\n");
			DescentConfig.reload(config);
			assertVoxels(true, 96, 1, 4096);
			assertFalse(DescentConfig.hybridRender);
			DescentConfig.voxelDirectRange = 35;
			DescentConfig.voxelPageBudget = 42;
			DescentConfig.voxelCachePages = 720;
			DescentConfig.save(config);
			DescentConfig.reload(folder.resolve("missing.properties"));
			assertVoxels(false, 32, 64, 1024);
			DescentConfig.reload(config);
			assertVoxels(true, 35, 42, 720);

			Files.writeString(config, "voxelDirectRange=-1\nvoxelPageBudget=997\nvoxelCachePages=0\n");
			DescentConfig.reload(config);
			assertVoxels(false, 8, 256, 64);
			Files.writeString(config, "voxelDirect=unknown\nvoxelDirectRange=NaN\nvoxelPageBudget=2.2\nvoxelCachePages=\n");
			DescentConfig.reload(config);
			assertVoxels(false, 32, 64, 1024);
		} finally {
			DescentConfig.reload(previous);
		}
	}

    @Test
    void microDebrisBudgetAllowsOffAndClampsRange() throws Exception {
        Path config = folder.resolve("chips.properties");
        Path previous = folder.resolve("previous.properties");
        DescentConfig.save(previous);
        try {
            Files.writeString(config, "microDebrisBudget=-1\nmicroDebrisRange=512\nsmokeBudget=-2\nsmokeRange=500\n");
            DescentConfig.reload(config);
            assertEquals(0, DescentConfig.microDebrisBudget);
            assertEquals(32, DescentConfig.microDebrisRange);
            assertEquals(0, DescentConfig.smokeBudget);
            assertEquals(384, DescentConfig.smokeRange);
            DescentConfig.save(config);
            DescentConfig.reload(folder.resolve("missing.properties"));
            assertEquals(48, DescentConfig.microDebrisBudget);
            assertEquals(16, DescentConfig.microDebrisRange);
            assertEquals(16, DescentConfig.smokeBudget);
            assertEquals(256, DescentConfig.smokeRange);
            DescentConfig.reload(config);
            assertEquals(0, DescentConfig.microDebrisBudget);
            assertEquals(32, DescentConfig.microDebrisRange);
            assertEquals(0, DescentConfig.smokeBudget);
            assertEquals(384, DescentConfig.smokeRange);
        } finally {
            DescentConfig.reload(previous);
        }
    }

	private static void assertVoxels(boolean enabled, int range, int uploads, int pages) {
		assertEquals(enabled, DescentConfig.voxelDirect);
		assertEquals(range, DescentConfig.voxelDirectRange);
		assertEquals(uploads, DescentConfig.voxelPageBudget);
		assertEquals(pages, DescentConfig.voxelCachePages);
	}

	@Test
	void localWireframeDoesNotChangeGlobalProfile() throws Exception {
		var config = folder.resolve("expedition.properties");
		var backup = folder.resolve("before.properties");
		DescentConfig.save(backup);
		try {
			Files.writeString(config,"presentationProfile=PS1_HYBRID\n");
			DescentConfig.reload(config);
			assertFalse(DescentConfig.subspaceWireframe);
			DescentConfig.subspaceWireframe=true;
			DescentConfig.save(config);
			DescentConfig.subspaceWireframe=false;
			DescentConfig.reload(config);
			assertEquals(true,DescentConfig.subspaceWireframe);
			assertEquals("PS1_HYBRID",DescentConfig.presentationProfile.name());
		} finally {
			DescentConfig.reload(backup);
		}
	}

	@Test
	void savingClientOptionsPreservesUnrecognizedKeysAndUpdatesKnownValues() throws Exception {
		Path configFile = folder.resolve("drmd.properties");
		Files.writeString(configFile, "futureAtmosphereQuality=3\nplanetFloor=" + !DescentConfig.planetFloor + "\n");

		DescentConfig.save(configFile);

		Properties saved = new Properties();
		try (var input = Files.newInputStream(configFile)) {
			saved.load(input);
		}
		assertEquals("3", saved.getProperty("futureAtmosphereQuality"));
		assertEquals(Boolean.toString(DescentConfig.planetFloor), saved.getProperty("planetFloor"));
		assertEquals(Boolean.toString(DescentConfig.planetFloorWithDistantHorizons), saved.getProperty("planetFloorWithDistantHorizons"));
	}

	@Test
	void cubismViewDefaultsOnAndSurvivesReloadWithPrerequisitesDisabled() throws Exception {
		Path config = folder.resolve("drmd.properties");
		Path previous = folder.resolve("previous.properties");
		DescentConfig.save(previous);
		try {
			DescentConfig.cubismFarView = false;
			DescentConfig.reload(config);
			assertEquals(true, DescentConfig.cubismFarView);
			Files.writeString(config, "hybridRender=false\nlevelSky=false\n");
			DescentConfig.cubismFarView = false;
			DescentConfig.reload(config);
			assertEquals(true, DescentConfig.cubismFarView);
			for (boolean enabled : new boolean[]{true, false}) {
				DescentConfig.cubismFarView = enabled;
				DescentConfig.save(config);
				DescentConfig.cubismFarView = !enabled;
				DescentConfig.reload(config);
				assertEquals(enabled, DescentConfig.cubismFarView);
				assertFalse(DescentConfig.hybridRender);
				assertFalse(DescentConfig.levelSky);
			}
		} finally {
			DescentConfig.reload(previous);
		}
	}

	@Test
	void savingLeavesMalformedExistingConfigAvailableForRecovery() throws Exception {
		Path configFile = folder.resolve("drmd.properties");
		String original = "futureAtmosphereQuality=" + '\\' + "u000Z\n";
		Files.writeString(configFile, original);

		DescentConfig.save(configFile);

		assertEquals(original, Files.readString(configFile));
	}
}
