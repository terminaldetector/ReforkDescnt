package com.terminaldetector.drmd;

import com.terminaldetector.drmd.weapon.projectile.ProjectilePrediction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ProjectilePredictionTest {
    @Test void fullSpeedIsPreservedBetweenServerPositions() {
        var prediction = new ProjectilePrediction();
        Vec3d start = new Vec3d(3, 4, 5), velocity = new Vec3d(0, 0, -8);
        prediction.accept(start);
        assertEquals(start.add(velocity), prediction.advance(start, velocity));
    }

    @Test void missingServerUpdatesCannotProduceUnlimitedFlight() {
        var prediction = new ProjectilePrediction();
        Vec3d start = new Vec3d(17, 206, -60), velocity = new Vec3d(0, 0, -.06);
        Vec3d current = start;
        prediction.accept(start);
        for (int tick = 0; tick < 200; tick++) current = prediction.advance(current, velocity);
        assertEquals(start.add(velocity.multiply(ProjectilePrediction.MAX_LEAD_TICKS)), current);
    }

    @Test void newServerPositionResetsThePredictionWindow() {
        var prediction = new ProjectilePrediction();
        Vec3d velocity = new Vec3d(8, 0, 0);
        prediction.accept(Vec3d.ZERO);
        Vec3d current = Vec3d.ZERO;
        for (int i = 0; i < 20; i++) current = prediction.advance(current, velocity);
        Vec3d authoritative = new Vec3d(80, 2, 4);
        prediction.accept(authoritative);
        assertEquals(authoritative.add(velocity), prediction.advance(current, velocity));
    }

    @Test void zeroVelocityAndVerticalTravelAreStable() {
        var prediction = new ProjectilePrediction();
        Vec3d start = new Vec3d(1, 2, 3);
        assertEquals(start, prediction.advance(start, Vec3d.ZERO));
        prediction.accept(start);
        assertEquals(new Vec3d(1, 10, 3), prediction.advance(start, new Vec3d(0, 8, 0)));
    }

    @Test void clippedNoseIsHeldWithoutRepeatedProbesUntilServerCorrection() {
        var prediction = new ProjectilePrediction();
        var origin = new Vec3d(-1, 12, 4);
        var velocity = new Vec3d(6, 1, 0);
        var wall = origin.add(velocity.multiply(.3));
        var probes = new AtomicInteger();
        prediction.accept(origin);
        assertEquals(wall, prediction.advance(origin, velocity, (from, to) -> {
            assertEquals(origin, from);
            assertEquals(origin.add(velocity), to);
            probes.incrementAndGet();
            return wall;
        }));
        for (int i = 0; i < 8; i++) {
            assertEquals(wall, prediction.advance(wall, velocity, (from, to) -> {
                probes.incrementAndGet();
                return to;
            }));
        }
        assertEquals(1, probes.get());

        var correction = new Vec3d(-6, 14, 4);
        prediction.accept(correction);
        assertEquals(correction.add(velocity), prediction.advance(wall, velocity, (from, to) -> {
            assertEquals(correction, from);
            return to;
        }));
    }
}
