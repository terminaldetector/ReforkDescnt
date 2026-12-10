package com.terminaldetector.drmd.client.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DescentConfigSaveTest {
	@TempDir
	Path folder;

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
	void savingLeavesMalformedExistingConfigAvailableForRecovery() throws Exception {
		Path configFile = folder.resolve("drmd.properties");
		String original = "futureAtmosphereQuality=" + '\\' + "u000Z\n";
		Files.writeString(configFile, original);

		DescentConfig.save(configFile);

		assertEquals(original, Files.readString(configFile));
	}
}
