package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.client.planet.HorizonExtent;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.util.math.Box;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LunarLightingTest {
    @Test void atmosphereAndWeatherDoNotRotateTheTerminator() {
        for (int phase=0;phase<8;phase++) {
            long time=phase*24000L+6000;
            var ground=LunarLighting.sample(phase,time,0,1,1);
            var space=LunarLighting.sample(phase,time,.5,0,1);
            assertEquals(ground.x(),space.x());
            assertEquals(ground.y(),space.y());
            assertEquals(ground.z(),space.z());
            assertEquals(1,space.x()*space.x()+space.y()*space.y()+space.z()*space.z(),1e-6);
            assertEquals(0,ground.shadowOpacity());
            assertEquals(1,space.shadowOpacity());
            assertEquals(1,space.transmission());
            assertTrue(ground.transmission() < .2);
        }
    }

    @Test void vanillaPhaseOrderAndNoonQuarterOrientation() {
        var full=LunarLighting.sample(0,6000,0,1,0);
        assertTrue(full.y() < -.99);
        for (int i=0;i<8;i++) {
            var phase=LunarLighting.sample(i,i*24000L+6000,0,1,0);
            double cos=phase.x()*full.x()+phase.y()*full.y()+phase.z()*full.z();
            assertEquals(Math.cos(i*Math.PI/4),cos,1e-6);
        }
        assertTrue(LunarLighting.sample(2,54000,0,1,0).z() < -.99);
        assertTrue(LunarLighting.sample(6,150000,0,1,0).z() > .99);
    }

    @Test void scaledCubesUseTheirOwnCenterForAllEightPhases() {
        for (var scale : PlanetScale.values()) {
            var b = scale.moonBounds();
            var moon = new Box(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
            var direction = moon.getCenter().subtract(0, 64, 0).normalize();
            for (int phase = 0; phase < 8; phase++) {
                var light = LunarLighting.sample(phase, phase * 24000L + 6000, 0, 1, 0, moon);
                double cosine = -direction.x * light.x() - direction.y * light.y() - direction.z * light.z();
                assertEquals(Math.cos(phase * Math.PI / 4), cosine, 1e-6, scale.name());
                assertEquals(1, light.x()*light.x() + light.y()*light.y() + light.z()*light.z(), 1e-6);
            }
        }
    }

    @Test void boundaryBetweenDaysIsContinuousEvenAtWrap() {
        for(int day=1;day<=8;day++) {
            var a=LunarLighting.sample(day-1,day*24000L-1,.75,1,0);
            var b=LunarLighting.sample(day%8,day*24000L,.75,1,0);
            assertEquals(a.x(),b.x(),1e-5);
            assertEquals(a.y(),b.y(),1e-5);
            assertEquals(a.z(),b.z(),1e-5);
        }
    }

    @Test void skyProjectionOpensToActualRadiusBeforeContactAndHaloStaysAboveAir() {
        double y=ContinuumAltitudeProfile.EARTH_REFERENCE_Y;
        double previous=LunarLighting.projectedRadius(y);
        assertTrue(previous>0 && previous<ArchonMoon.RADIUS/4);
        for (int h=1;h<=10050;h++) {
            double current=LunarLighting.projectedRadius(y+h);
            assertTrue(current>=previous && current<=ArchonMoon.RADIUS);
            if (h>=5000) assertEquals(ArchonMoon.RADIUS,current);
            previous=current;
        }
        assertEquals(0,HorizonExtent.airglow(y));
        assertEquals(0,HorizonExtent.airglow(Double.NaN));
        assertEquals(1,HorizonExtent.airglow(y+5000));
    }
}
