package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.world.level.PlanetGeology;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.LunarTransferRoute;
import net.minecraft.util.math.Box;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaftTransitTest {
    @Test void requiresExplicitAlignedSingleAxisAndStaysInsideTheDesignatedLane() {
        assertEquals(0, ShaftTransit.direction(0,0,0,-1,0));
        assertEquals(0, ShaftTransit.direction(1,1,0,1,0));
        assertEquals(0, ShaftTransit.direction(1,0,1,1,0));
        assertEquals(0, ShaftTransit.direction(1,0,0,.95,.3));
        assertEquals(-1, ShaftTransit.direction(1,0,0,-1,0));
        assertEquals(1, ShaftTransit.direction(-1,0,0,-1,0));
        assertEquals(-1, ShaftTransit.direction(0,0,-1,0,1));
        assertEquals(1, ShaftTransit.direction(0,0,-1,0,-1));
        assertEquals(120, ShaftTransit.lane(256,0));
        assertEquals(48, ShaftTransit.lane(256,160));
        assertEquals(0, ShaftTransit.lane(256,80));
        assertEquals(0, ShaftTransit.lane(262,6));
        assertEquals(0, ShaftTransit.lane(260,160));
    }

    @Test void crossesEveryScaledJunctionAtManeuveringSpeedInEitherDirection() {
        for (var scale : PlanetScale.values()) for (int direction : new int[]{-1,1}) {
            for (int i=0; i<6; i++) {
                int hub = PlanetGeology.hubY(scale,i);
                double y = hub - direction * 84;
                double speed = 120;
                int slowTicks = 0;
                for (int t=0; t<100 && (y-hub)*direction<13; t++) {
                    speed = ShaftTransit.approach(scale,y,direction,speed * direction,120);
                    y += direction * speed / 20;
                    if (Math.abs(y-hub) <= 12) {
                        assertTrue(speed <= 12.00001);
                        slowTicks++;
                    }
                }
                assertTrue(slowTicks>=39);
                assertTrue((y-hub)*direction>=13);
            }
        }
        assertEquals(4.8, ShaftTransit.approach(PlanetScale.EXTREME,-500,1,0,120),1e-7);
        assertEquals(48, ShaftTransit.approach(PlanetScale.EXTREME,-500,1,48,48),1e-7);
    }

    @Test void stopsBeforeAClosedOrUnknownSectionEvenOnAFourColumnSeam() {
        for (int dir : new int[]{1,-1}) {
            double front = -10000;
            double boundary = front + dir * 47;
            for (int i=0; i<30; i++) {
                Box hull = new Box(255.7,dir>0 ? front-1.8 : front,-.3,256.3,dir>0 ? front : front+1.8,.3);
                double speed = ShaftTransit.clearedSpeed(hull,dir,120,
                        (x,y,z) -> x!=255 || z!=0 || (dir>0 ? y<boundary : y>=boundary));
                front += dir * speed / 20;
                assertTrue((boundary-front)*dir >= 1.25-1e-8);
            }
            assertEquals(1.25,(boundary-front)*dir,1e-6);
        }
    }

    @Test void openAirScanIsBoundedAndRespondsToAnImmediateObstruction() {
        var hull=new Box(255.7,-130001.8,-.3,256.3,-130000,.3);
        int[] samples={0};
        assertEquals(120,ShaftTransit.clearedSpeed(hull,1,120,(x,y,z)->{ samples[0]++;return true; }),1e-8);
        assertTrue(samples[0] <= 4*54);
        assertEquals(0,ShaftTransit.clearedSpeed(hull,1,120,(x,y,z)->false));
        assertEquals(0,ShaftTransit.clearedSpeed(hull,-1,120,(x,y,z)->false));
    }

    @Test void orbitalAssistBrakesForBothPolesAndAllSevenDistricts() {
        assertEquals(120,ShaftTransit.lunarLane(2048,0));
        assertEquals(48,ShaftTransit.lunarLane(1792,0));
        assertEquals(0,ShaftTransit.lunarLane(2048,9));
        for (var scale : PlanetScale.values()) {
            var route=LunarTransferRoute.of(scale);
            for (int direction:new int[]{-1,1}) {
                double y=direction>0 ? LunarTransferRoute.LAUNCH_Y : route.deck(3);
                double speed=0;
                int stops=0;
                boolean cruising=false;
                for (int tick=0; tick<50000 && route.inRange(y,false); tick++) {
                    double distance=route.nextStop(y,direction,false,12);
                    speed=ShaftTransit.arrivalSpeed(distance,direction,direction*speed,120);
                    assertTrue(speed>0 && speed<=120);
                    if (speed>60) cruising=true;
                    if (distance>=0 && distance<speed/20) {
                        assertTrue(speed<=12.00001);
                        stops++;
                    }
                    y+=direction*speed/20;
                }
                assertTrue(cruising && stops>=14);
                assertFalse(route.inRange(y,false));
            }
        }
    }
}
