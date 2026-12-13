package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RegionalWeatherTest {
    @Test void frontsAreSharedBetweenOverflightAndGroundThroughAllSeasons() {
        for (int r : new int[]{32_000,64_000,128_000,256_000}) {
            var pos = new Vec3d(0,r,0);
            var visible = new ArrayList<StormFront>();
            boolean rain = false, quiet = false, lightning = false;
            for (long t=0;t<StormFront.PERIOD*12;t+=103) {
                var sample = RegionalWeather.sample(421,t,r,pos,true);
                assertEquals(0,sample.wind().dotProduct(pos),1e-6);
                assertTrue(sample.wind().length() <= 18.00001);
                if (sample.rain() > .35f) rain = true;
                if (sample.cloud() == 0) quiet = true;
                if (sample.thunder() > .65f) lightning = true;
                RegionalWeather.visibleFronts(visible,421,t,r,pos,5100);
                double cloud = visible.stream().mapToDouble(cell -> cell.intensityAt(pos)).max().orElse(0);
                assertEquals(cloud, sample.cloud(), 1e-6);
            }
            assertTrue(quiet && rain && lightning, "radius " + r);
        }
    }

    @Test void stormHasAnAltitudeEnvelopeAndHonoursShelter() {
        int radius = 128_000;
        var site = new Vec3d(0, radius, 0);
        long tick = 0;
        while (tick < 150_000 && !RegionalWeather.sample(99,tick,radius,site,true).interference(tick)) tick += 5;
        assertTrue(tick < 150_000);
        var local = RegionalWeather.sample(99,tick,radius,site,true);
        assertTrue(local.rain() > .6);
        assertSame(RegionalWeather.CLEAR, RegionalWeather.sample(99,tick,radius,site,false));
        assertSame(RegionalWeather.CLEAR, RegionalWeather.sample(99,tick,radius,site.add(0,-100,0),true));
        assertSame(RegionalWeather.CLEAR, RegionalWeather.sample(99,tick,radius,site.add(0,2000,0),true));
        assertEquals(0, RegionalWeather.sample(99,tick,radius,site.add(0,450,0),true).rain());
        assertEquals(local, RegionalWeather.sample(99,tick,radius,site,true));
    }

    @Test void frontTraversesAGreatCircleAndWindStaysTangentAwayFromSpawn() {
        int radius = 64_000;
        int i = 11;
        long tick = 0;
        StormFront a;
        do { a = StormFront.at(20,tick++,radius,i,i,0); }
        while (tick < 10_000 && (a == null || a.phase() != StormFront.Phase.MATURE));
        assertNotNull(a);
        var b = StormFront.at(20,tick,radius,i,i,0);
        assertEquals(a.id(), b.id());
        assertEquals(radius, b.centre().length(), 1e-7);
        assertTrue(b.centre().subtract(a.centre()).dotProduct(a.heading()) > .1);
        var weather = RegionalWeather.sample(20,tick,radius,b.centre(),true);
        assertTrue(weather.wind().lengthSquared() > 0);
        assertEquals(0,b.centre().dotProduct(weather.wind()),1e-6);
    }

    @Test void airPushDependsOnMassAndHasNoImpulseAtMatchingVelocity() {
        var hull = new OrbitalHull(List.of(BlockPos.ORIGIN), new Vec3(.5,.5,.5));
        var wind = new Vec3(12,0,0);
        var light = new D6PhysicsBody().withMass(1);
        var heavy = new D6PhysicsBody().withMass(4);
        var coasting = new D6PhysicsBody().withMass(1).withLinearVelocity(wind);
        for (var body : new D6PhysicsBody[]{light,heavy,coasting}) {
            BlockBodyAirDrag.accumulate(body,hull,1,.05,wind);
            body.integrateForces(.05);
        }
        assertTrue(light.linearVelocity().x() > heavy.linearVelocity().x());
        assertTrue(heavy.linearVelocity().x() > 0 && light.linearVelocity().x() < 1);
        assertEquals(wind,coasting.linearVelocity());
    }
}
