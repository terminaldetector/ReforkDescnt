package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.contraption.boarding.FlightVolumeInterest;
import com.terminaldetector.drmd.world.contraption.BodyVolumePlan;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FlightVolumeInterestTest {
    @Test void realVelocityRequestsAheadAcrossBothSignedHeightBoundaries(){
        var up=FlightVolumeInterest.plan(new Vec3d(40.5,254.35,40.5),new Vec3d(0,41.5,0),.6,1.8,-16384,16384);
        assertFalse(up.isEmpty());assertTrue(up.stream().anyMatch(c->c.maxY()>=17));
        var down=FlightVolumeInterest.plan(new Vec3d(40.5,-510,40.5),new Vec3d(0,-41.5,0),.6,1.8,-16384,16384);
        assertTrue(down.stream().anyMatch(c->c.minY()<=-34));
    }
    @Test void administrativeVelocityCannotAllocateAnUnboundedLeaseOrLeaveRegistryHeight(){
        for(int x=0;x<16;x++)for(int y=0;y<16;y++){
            var plan=FlightVolumeInterest.plan(new Vec3d(x,16380-y,15-x),new Vec3d(1e9,1e9,-1e9),.6,1.8,-16384,16384);
            assertTrue(plan.size()<=FlightVolumeInterest.MAX_COLUMNS);
            assertTrue(plan.stream().mapToLong(c->(long)c.maxY()-c.minY()+1).sum()<=FlightVolumeInterest.MAX_CUBES);
            assertTrue(plan.stream().allMatch(c->c.maxY()<1024&&c.minY()>=-1024));
        }
        assertTrue(FlightVolumeInterest.plan(Vec3d.ZERO,new Vec3d(Double.NaN,0,0),.6,1.8,-16384,16384).isEmpty());
    }

    @Test void slowReadinessExtendsTheSameVerticalCorridor() {
        var position = new Vec3d(40.5, 8000, 40.5);
        var velocity = new Vec3d(0, 58, 0);
        var warm = FlightVolumeInterest.plan(position, velocity, Vec3d.ZERO, .6, 1.8, -16384, 16384, 2);
        var cold = FlightVolumeInterest.plan(position, velocity, Vec3d.ZERO, .6, 1.8, -16384, 16384, 24);
        assertEquals(1, warm.size());
        assertEquals(1, cold.size());
        assertEquals(warm.getFirst().key(), cold.getFirst().key());
        assertEquals(warm.getFirst().minY(), cold.getFirst().minY());
        assertTrue(cold.getFirst().maxY() >= warm.getFirst().maxY() + 2);
        assertTrue(cold.getFirst().maxY() > (8000 + 32) / 16);
    }

    @Test void mountedHullKeepsItsWiderNearVolumeAndLooksAheadInThreeAxes() {
        var position = new Vec3d(13.25, 5261.5, 13.25);
        var hull = new Box(12.15, position.y, 12.15, 14.35, 5262.7, 14.35);
        var suit = FlightVolumeInterest.plan(position, Vec3d.ZERO, .6, 1.8, -16384, 16384);
        var forecast = FlightVolumeInterest.plan(hull, new Vec3d(10, 48, 10), Vec3d.ZERO,
                -16384, 16384, 9);

        assertFalse(contains(suit, 1, 328, 1));
        assertTrue(contains(forecast, 1, 328, 1));
        assertTrue(contains(forecast, 1, 330, 1));
    }

    @Test void farDiagonalOverflowKeepsNearHullAndContiguousPrefix() {
        var position = new Vec3d(15.7, 4000, 15.7);
        var near = FlightVolumeInterest.plan(position, Vec3d.ZERO, .6, 1.8, -16384, 16384);
        var forecast = FlightVolumeInterest.plan(position, new Vec3d(900, 600, 900),
                .6, 1.8, -16384, 16384);

        assertFalse(near.isEmpty());
        assertTrue(forecast.size() > near.size());
        assertTrue(forecast.size() <= FlightVolumeInterest.MAX_COLUMNS);
        assertTrue(forecast.stream().mapToInt(column -> column.maxY() - column.minY() + 1).sum()
                <= FlightVolumeInterest.MAX_CUBES);
        for (var column : near) {
            assertTrue(contains(forecast, column.x(), column.minY(), column.z()));
            assertTrue(contains(forecast, column.x(), column.maxY(), column.z()));
        }
        // The last safely admitted stretch must not leap over any cube on the actual ray.
        var direction = new Vec3d(900, 600, 900).normalize();
        boolean outside = false;
        int covered = 0;
        for (int step = 0; step < 96; step++) {
            var point = position.add(direction.multiply(step));
            boolean present = contains(forecast, (int) Math.floor(point.x / 16),
                    (int) Math.floor(point.y / 16), (int) Math.floor(point.z / 16));
            if (present) {
                assertFalse(outside, "forecast after a gap at " + point);
                covered++;
            } else {
                outside = true;
            }
        }
        assertTrue(covered >= 32);
    }

    @Test void forecastTurnsWithAccelerationAndStopsPredictingPastBraking() {
        var position = new Vec3d(40, 10005, 40);
        var straight = FlightVolumeInterest.plan(position, new Vec3d(40, 0, 0), Vec3d.ZERO,
                .6, 1.8, -16384, 16384, 24);
        var braking = FlightVolumeInterest.plan(position, new Vec3d(40, 0, 0), new Vec3d(-60, 0, 0),
                .6, 1.8, -16384, 16384, 24);
        var turn = FlightVolumeInterest.plan(position, new Vec3d(30, 0, 0), new Vec3d(0, 45, 0),
                .6, 1.8, -16384, 16384, 24);
        assertTrue(maxColumnX(straight) > maxColumnX(braking));
        assertTrue(turn.stream().mapToInt(BodyVolumePlan.Column::maxY).max().orElseThrow()
                > straight.stream().mapToInt(BodyVolumePlan.Column::maxY).max().orElseThrow());
    }

    private static boolean contains(List<BodyVolumePlan.Column> columns, int x, int y, int z) {
        return columns.stream().anyMatch(column -> column.x() == x && column.z() == z
                && column.minY() <= y && y <= column.maxY());
    }

    private static int maxColumnX(List<BodyVolumePlan.Column> columns) {
        return columns.stream().mapToInt(BodyVolumePlan.Column::x).max().orElseThrow();
    }
}
