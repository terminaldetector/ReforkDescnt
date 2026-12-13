package com.terminaldetector.drmd.client.config;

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
	void cubismViewRequiresOptInAndSurvivesReloadWithPrerequisitesDisabled() throws Exception {
		Path config = folder.resolve("drmd.properties");
		Path previous = folder.resolve("previous.properties");
		DescentConfig.save(previous);
		try {
			DescentConfig.cubismFarView = true;
			DescentConfig.reload(config);
			assertFalse(DescentConfig.cubismFarView);
			Files.writeString(config, "hybridRender=false\nlevelSky=false\n");
			DescentConfig.cubismFarView = true;
			DescentConfig.reload(config);
			assertFalse(DescentConfig.cubismFarView);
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
