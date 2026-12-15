package com.terminaldetector.drmd.client.cloud;

import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import com.terminaldetector.drmd.world.atmosphere.StormFront;
import com.terminaldetector.drmd.world.level.TechCity;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class RegionalCloudProfileTest {
    @Test void industrialHazeFollowsTheCityAtNightAndFadesAtSunrise() {
        int x = TechCity.CENTER_X, z = TechCity.CENTER_Z, y = TechCity.DECK_Y;
        assertEquals(1, RegionalCloudProfile.glow(-1, x, y, z));
        assertEquals(1, RegionalCloudProfile.glow(-1, x, y + TechCity.HEIGHT + 300, z));
        assertEquals(0, RegionalCloudProfile.glow(1, x, y, z));
        assertEquals(0, RegionalCloudProfile.glow(-1, x + 10000, y, z));
        assertEquals(0, RegionalCloudProfile.glow(-1, x, y + 10000, z));
        double twilight = RegionalCloudProfile.glow(-.14, x, y, z);
        assertTrue(twilight > .49 && twilight < .51);
    }

    @Test void regionalClockSelectsTheSameMatureStormAboveTheDistrict() {
        int radius = 128000;
        var surface = new Vec3d(TechCity.CENTER_X, radius + TechCity.DECK_Y - 64, TechCity.CENTER_Z)
                .normalize().multiply(radius);
        var fronts = new ArrayList<StormFront>();
        // SHA-obfuscated biome seed for world seed 314159.
        var seed = 4405466719111305202L;
        for (long tick : new long[]{154020,154220,154520}) {
            RegionalWeather.visibleFronts(fronts, seed, tick, radius, surface, 5500);
            var storm = fronts.stream().filter(f -> f.electrical() && f.intensityAt(surface) > .95)
                    .findFirst().orElseThrow();
            assertEquals(StormFront.Phase.MATURE, storm.phase());
            assertEquals(RegionalWeather.TOP, RegionalCloudProfile.top(storm));
            assertTrue(RegionalCloudProfile.tail(storm) > 0);
        }
    }
}
