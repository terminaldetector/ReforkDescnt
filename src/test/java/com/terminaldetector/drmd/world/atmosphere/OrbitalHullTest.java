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

    private static D6PhysicsBody body(Vec3 direction) {
        return new D6PhysicsBody().withMass(4).withInertia(D6Mat3.IDENTITY)
                .withLinearVelocity(direction.scaled(45));
    }

    private static double energy(D6PhysicsBody body) {
        return .5 * (body.mass() * body.linearVelocity().lengthSquared() + body.angularMomentum().dot(body.angularVelocity()));
    }
}
