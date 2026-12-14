package com.terminaldetector.drmd.world.compat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.LunarTransferRoute;
import com.terminaldetector.drmd.world.level.PlanetScale;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CubicDhGenerationBandsTest {
    @Test
    void cubicMoonProviderAdmitsOrbitAndFullLunarHeight() throws Exception {
        checkContinuumBand("ungravity_cubic_moon", ContinuumAltitudeProfile.moonBounds(true));
    }

    @Test
    void olderContinuumProviderAdmitsOrbitAndItsOriginalMoon() throws Exception {
        checkContinuumBand("ungravity_continuum", ContinuumAltitudeProfile.moonBounds(false));
    }

    private static void checkContinuumBand(String preset, ContinuumAltitudeProfile.MoonBounds moon) throws Exception {
        JsonObject band = readBand(preset);
        int groundMin = band.get("generation_min_y").getAsInt();
        int groundMax = groundMin + band.get("generation_height").getAsInt();
        int orbitalMin = band.get("lod_sky_min_y").getAsInt();
        int orbitalMax = band.get("lod_sky_max_y").getAsInt();

        assertEquals(ContinuumTerrain.SURFACE_LIMIT_Y, groundMax);
        assertEquals(ContinuumAltitudeProfile.END_START_Y, orbitalMin);
        assertEquals(moon.maxY(), orbitalMax);
        assertEquals(moon.maxY(), band.get("air_above_y").getAsInt());
        assertTrue(moon.minY() >= orbitalMin && moon.surfaceY() < orbitalMax);
    }

    @Test void farPoleGantryIsInsideGeneratedCubesAndSkyLods() throws Exception {
        String base = "/resourcepacks/engineered_huge/data/drmd/";
        var bands = readJson(base+"bettercubicchunks/bands.json");
        for (var scale : PlanetScale.values()) {
            var name = "continuum_"+scale.id();
            var band = bands.getAsJsonObject("drmd:"+name);
            var noise = readJson(base+"worldgen/noise_settings/"+name+".json").getAsJsonObject("noise");
            int end = noise.get("min_y").getAsInt()+noise.get("height").getAsInt();
            int deck = LunarTransferRoute.of(scale).deck(LunarTransferRoute.STATIONS-1);
            assertTrue(end > deck + 48, name);
            assertEquals(0, end % 16);
            assertEquals(end, band.get("air_above_y").getAsInt());
            assertEquals(end, band.get("lod_sky_max_y").getAsInt());
        }
    }

    private static JsonObject readBand(String preset) throws Exception {
        String path = "/resourcepacks/" + preset + "/data/drmd/bettercubicchunks/bands.json";
        return readJson(path).getAsJsonObject("drmd:" + preset);
    }

    private static JsonObject readJson(String path) throws Exception {
        var source = CubicDhGenerationBandsTest.class.getResourceAsStream(path);
        assertNotNull(source, path);
        try (var reader = new InputStreamReader(source, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
