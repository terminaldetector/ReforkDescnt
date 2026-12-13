package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrbitalHullTest {
    private static final Vec3 X = new Vec3(1, 0, 0);
    private static final Vec3 Y = new Vec3(0, 1, 0);
    private static final Vec3 Z = new Vec3(0, 0, 1);
    private static final BlockPos BASE = new BlockPos(-3, -1, 2);

    @Test void openFrameDoesNotPresentItsWholeBoundingBoxToAir() {
        var frame = new OrbitalHull(List.of(BASE, BASE.up(), BASE.east()), new Vec3(-2, 0, 2.5));
        assertEquals(2, frame.area(X));
        assertEquals(2, frame.area(Y));
        assertEquals(3, frame.area(Z));
        assertEquals(3, frame.area(Z.scaled(-1)));
        assertEquals(5 / Math.sqrt(2), frame.area(new Vec3(0, Math.sqrt(.5), Math.sqrt(.5))), 1e-12);
    }

    @Test void separatedPlatesShieldInnerFacesUntilTheLeadingCellIsLost() {
        for (Direction face : Direction.values()) {
            var front = BASE.offset(face, 7);
            var grid = new OrbitalHull(List.of(BASE, front), X);
            assertTrue(grid.exposed(front, face));
            assertFalse(grid.exposed(BASE, face));
            assertTrue(grid.exposed(BASE, face.getOpposite()));
            assertFalse(grid.exposed(front, face.getOpposite()));
            assertTrue(new OrbitalHull(List.of(BASE), X).exposed(BASE, face));
        }
        var a = new BlockPos(-32, 0, 0);
        var b = new BlockPos(127, 0, 0);
        var wide = new OrbitalHull(List.of(b, BASE, a), X);
        assertTrue(wide.exposed(b, Direction.EAST));
        assertTrue(wide.exposed(a, Direction.WEST));
    }

    @Test void asymmetricMassProducesTorqueAndRotationCarriesItIntoWorldAxes() {
        var plate = new OrbitalHull(List.of(BASE, BASE.up()), new Vec3(-2.5, -.25, 2.5));
        var straight = body(X);
        BlockBodyAirDrag.accumulate(straight, plate, 1, .05);
        assertTrue(straight.accumulatedForce().x() < 0);
        assertEquals(-.25 * straight.accumulatedForce().x(), straight.accumulatedTorque().z(), 1e-9);
        var turned = body(X).withRotation(new Quat(Math.sqrt(.5), 0, 0, Math.sqrt(.5)));
        BlockBodyAirDrag.accumulate(turned, plate, 1, .05);
        assertEquals(-straight.accumulatedTorque().z(), turned.accumulatedTorque().y(), 1e-9);
        double before = energy(turned);
        turned.integrateForces(.05);
        assertTrue(energy(turned) < before);
    }

    @Test void solidRodMatchesAnalyticDragButAnOpenFrameHasLessResistance() {
        var full = new OrbitalHull(List.of(BASE, BASE.east(), BASE.east(2)), new Vec3(-1.5, -.5, 2.5));
        var open = new OrbitalHull(List.of(BASE, BASE.east(2)), new Vec3(-1.5, -.5, 2.5));
        var box = new BodyBounds(new Vec3(-3, -1, 2), new Vec3(0, 0, 3));
        var velocity = new Vec3(1, -2, 3);
        var solid = body(velocity).withMass(100);
        var reference = body(velocity).withMass(100);
        var damaged = body(velocity).withMass(100);
        double density = AtmosphereColumn.sampleContinuum(0, 523_296).density();
        BlockBodyAirDrag.accumulate(solid, full, density, .05);
        BlockBodyAirDrag.accumulate(reference, box, 523_296, .05);
        BlockBodyAirDrag.accumulate(damaged, open, density, .05);
        assertEquals(reference.accumulatedForce(), solid.accumulatedForce());
        assertEquals(0, solid.accumulatedTorque().lengthSquared());
        assertTrue(damaged.accumulatedForce().lengthSquared() < solid.accumulatedForce().lengthSquared());
    }

    @Test void vacuumAndRecedingPressureCentreDoNotGenerateAnImpulse() {
        var wing = new OrbitalHull(List.of(BASE, BASE.up()), new Vec3(-2.5, -0.25, 2.5));
        var body = body(X);
        BlockBodyAirDrag.accumulate(body, wing, 0, .05);
        assertEquals(0, body.accumulatedForce().lengthSquared());
        body.withLinearVelocity(X.scaled(.1)).withAngularVelocity(Z);
        BlockBodyAirDrag.accumulate(body, wing, 1, .05);
        assertEquals(0, body.accumulatedForce().lengthSquared());
        assertEquals(0, body.accumulatedTorque().lengthSquared());
    }

    @Test void tumblingRodHeatsAtTheTipsButSpinAboutItsAxisDoesNotSweepTheHull() {
        var zero = new Vec3(0, 0, 0);
        var rod = java.util.stream.IntStream.rangeClosed(-60, 60)
                .mapToObj(i -> new BlockPos(i, 0, 0)).toList();
        var hull = new OrbitalHull(rod, new Vec3(.5, .5, .5));
        var spin = Z.scaled(2);
        double speed = hull.thermalSpeed(zero, spin);
        assertEquals(2 * Math.sqrt(60 * 61 / 3.), speed, 1e-10);
        assertEquals(0, hull.thermalSpeed(zero, X.scaled(2)));
        assertTrue(OrbitalReentryThermal.exposure(64, 523296, speed) > 0);
        assertEquals(0, OrbitalReentryThermal.exposure(2500, 523296, speed));
        assertFalse(OrbitalReentryThermal.canHeat(hull.cellVelocity(BlockPos.ORIGIN, zero, spin).lengthSquared()));
        assertEquals(120, hull.cellVelocity(rod.getLast(), zero, spin).y());
        assertEquals(-120, hull.cellVelocity(rod.getFirst(), zero, spin).y());
    }

    @Test void spinAndTranslationChooseOppositeLeadingFacesWhileInnerPlatesStayShielded() {
        var a = new BlockPos(0, -50, 0);
        var b = new BlockPos(0, 50, 0);
        var hull = new OrbitalHull(List.of(a, a.east(4), b, b.east(4)), new Vec3(2.5, .5, .5));
        var v = X.scaled(40);
        var spin = Z.scaled(2);
        var left = hull.cellVelocity(a, v, spin);
        var right = hull.cellVelocity(b, v, spin);
        var leadingA = Direction.getFacing(left.x(), left.y(), left.z());
        var leadingB = Direction.getFacing(right.x(), right.y(), right.z());
        assertEquals(Direction.EAST, leadingA);
        assertEquals(Direction.WEST, leadingB);
        assertFalse(hull.exposed(a, leadingA));
        assertTrue(hull.exposed(a.east(4), leadingA));
        assertTrue(hull.exposed(b, leadingB));
        assertFalse(hull.exposed(b.east(4), leadingB));
    }

    @Test void cachedSpeedMatchesDirectRigidPointVelocitiesOnAsymmetricProjections() {
        var cells = List.of(BASE, BASE.up(), BASE.east(2), BASE.east(2).south(3), BASE.north(4).down(5));
        var centre = new Vec3(-2.1, -1.7, 1.9);
        var hull = new OrbitalHull(cells, centre);
        var random = new java.util.Random(7132);
        for (int step = 0; step < 128; step++) {
            var v = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scaled(30);
            var w = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
            var body = body(X).withLinearVelocity(v).withAngularVelocity(w);
            double expected = 0;
            for (var face : List.of(Direction.EAST, Direction.UP, Direction.SOUTH)) {
                double sum = 0;
                int n = 0;
                for (var p : cells) if (hull.exposed(p, face)) {
                    var offset = new Vec3(p.getX()+.5, p.getY()+.5, p.getZ()+.5).minus(centre);
                    var point = body.velocityAtPoint(offset);
                    assertEquals(point, hull.cellVelocity(p, v, w));
                    double normal = face == Direction.EAST ? point.x() : face == Direction.UP ? point.y() : point.z();
                    sum += normal * normal;
                    n++;
                }
                expected += sum/n;
            }
            assertEquals(Math.sqrt(expected), hull.thermalSpeed(v, w), 1e-10);
            assertEquals(v.length(), hull.thermalSpeed(v, new Vec3(0,0,0)), 1e-10);
        }
    }

    private static D6PhysicsBody body(Vec3 direction) {
        return new D6PhysicsBody().withMass(4).withInertia(D6Mat3.IDENTITY)
                .withLinearVelocity(direction.scaled(45));
    }

    private static double energy(D6PhysicsBody body) {
        return .5 * (body.mass() * body.linearVelocity().lengthSquared() + body.angularMomentum().dot(body.angularVelocity()));
    }
}
