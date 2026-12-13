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
