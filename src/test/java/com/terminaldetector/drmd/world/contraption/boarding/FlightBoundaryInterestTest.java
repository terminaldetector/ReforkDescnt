package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.world.contraption.BodyVolumePlan;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightBoundaryInterestTest {
    private static FlightVolumeInterest.Forecast forecast(double feet, double velocity) {
        return new FlightVolumeInterest.Forecast(new Box(8.2,feet,8.2,8.8,feet+1.8,8.8),
                new Vec3d(0,velocity,0), Vec3d.ZERO,-16384,523296,24);
    }

    @Test void approachingLunarBorePrioritizesBlockingCubeEvenOnLongForecast() {
        var flight=forecast(10077.2,57);
        var column=flight.plan().getFirst();
        assertTrue(column.maxY()>=634);
        assertTrue(column.centerY()>630);
        assertEquals(630,flight.priorityY(column));
        assertEquals(flight,forecast(10077.2,57));
        assertNotEquals(flight,forecast(10077.2,-57));
        assertEquals(flight.plan(),FlightVolumeInterest.plan(new Vec3d(8.5,10077.2,8.5),
                flight.velocity(),Vec3d.ZERO,.6,1.8,-16384,523296,24));
    }

    @Test void signedBoundariesAndReversalsRetainTheSameColumn() {
        var column=new BodyVolumePlan.Column(0,0,-37,-28);
        assertEquals(-33,forecast(-511,-57).priorityY(column));
        assertEquals(-31,forecast(-511,57).priorityY(column));
        assertEquals(column.centerY(),forecast(-511,0).priorityY(column));
        assertEquals(-33,forecast(-512,-57).priorityY(column));
    }

    @Test void onlySupplementaryColumnsNeedTheirOwnNativeViewer() {
        assertTrue(forecast(-512, 0).supplemental(0, -32, 0).isEmpty());
        var rising = forecast(-512, 57);
        assertEquals(rising.plan(), rising.supplemental(0, -32, 0));
        var forward = new FlightVolumeInterest.Forecast(new Box(-1, 64, -1, 0, 66, 0),
                new Vec3d(-57, 0, 0), Vec3d.ZERO, -64, 320, 9);
        var extra = forward.supplemental(-1, 4, -1);
        assertFalse(extra.isEmpty());
        assertEquals(forward.plan().stream().filter(c -> c.x() < -2).toList(), extra);
        // A pilot offset from the hull changes the filter even for an unchanged forecast.
        assertEquals(forward.plan(), forward.supplemental(2, 4, -1));
    }

    @Test void quickHullBoundNeverSuppressesAnUncoveredFlightSegment() {
        var random = new java.util.Random(6400);
        for (int i = 0; i < 300; i++) {
            int x = random.nextInt(-32, 32), y = random.nextInt(-500, 30_000), z = random.nextInt(-32, 32);
            var flight = new FlightVolumeInterest.Forecast(
                    new Box(0, 0, 0, .6, 1.8, .6).offset(x * 16 + random.nextInt(16),
                            y * 16 + random.nextInt(16), z * 16 + random.nextInt(16)),
                    new Vec3d(random.nextInt(-40,41), random.nextInt(-30,31), random.nextInt(-40,41)),
                    new Vec3d(random.nextInt(-90,91), random.nextInt(-20,21), random.nextInt(-10,11)),
                    -16384, 523296, random.nextInt(30));
            assertEquals(flight.plan().stream().filter(c -> Math.abs(x - c.x()) > 1 || Math.abs(z - c.z()) > 1
                    || c.minY() < y - 1 || c.maxY() > y + 1).toList(), flight.supplemental(x,y,z));
        }
    }

    @Test void priorityCanNeverAddCubesOutsideAdmittedRange() {
        for (double direction : new double[]{-57,0,57}) {
            for (double y : new double[]{-16384,-512,0,10077.2,523294}) {
                var flight=forecast(y,direction);
                assertFalse(flight.plan().isEmpty());
                for (var column : flight.plan()) {
                    int target=flight.priorityY(column);
                    assertTrue(target>=column.minY()&&target<=column.maxY());
                }
            }
        }
    }
}
