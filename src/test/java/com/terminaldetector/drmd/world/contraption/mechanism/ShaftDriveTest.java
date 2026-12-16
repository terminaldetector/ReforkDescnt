package com.terminaldetector.drmd.world.contraption.mechanism;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaftDriveTest {
    @Test void wrenchConnectsPassiveAndPoweredPairsAndKeepsLinearRail() {
        assertEquals(BodyJointConstraint.Kind.HINGE, MechanicalBearingSystem.jointKind(false,true,false));
        assertEquals(BodyJointConstraint.Kind.FIXED, MechanicalBearingSystem.jointKind(false,false,true));
        assertEquals(BodyJointConstraint.Kind.MOTOR, MechanicalBearingSystem.jointKind(false,false,false));
        assertEquals(BodyJointConstraint.Kind.SLIDER, MechanicalBearingSystem.jointKind(true,true,false));
    }

    @Test void localShaftChainCannotMultiplyThePoweredSpeed() {
        for (int p = 0; p <= 15; p++) {
            double rpm = ShaftDrive.localRpm(p, false);
            assertEquals(MechanicalBearingSystem.MAX_SPEED * p/15, ShaftDrive.targetSpeed(rpm,false,false),1e-9);
            assertEquals(-rpm, ShaftDrive.localRpm(p,true),1e-9);
        }
    }

    @Test void rearSocketFindsTheCorrectShaftOnAllSixFacesAtCubicAltitudes() {
        var shaft = new BlockPos(-123, 100_874, -1);
        for (var direction : Direction.values()) {
            var axis = Vec3d.of(direction.getVector());
            var rear = Vec3d.ofCenter(shaft).add(axis.multiply(.5));
            assertEquals(new ShaftDrive.Socket(shaft, direction), ShaftDrive.socket(rear, axis, Vec3d.ZERO));
        }
    }

    @Test void slidingPastOrTurningAwayCannotPickUpPower() {
        var face = new Vec3d(3, 6.5, -7.5);
        var east = new Vec3d(1, 0, 0);
        assertNotNull(ShaftDrive.socket(face.add(.001, 0, 0), east, Vec3d.ZERO));
        assertNull(ShaftDrive.socket(face.add(.1, 0, 0), east, Vec3d.ZERO));
        assertNull(ShaftDrive.socket(face.add(0, .1, 0), east, Vec3d.ZERO));
        assertNull(ShaftDrive.socket(face, new Vec3d(.99, .14, 0).normalize(), Vec3d.ZERO));
        assertNull(ShaftDrive.socket(face, east, new Vec3d(0, 1, 0)));
        assertNull(ShaftDrive.socket(face, east, new Vec3d(Double.NaN, 0, 0)));
    }

    @Test void gearboxOutputsPreserveTheFaceReferenceOnAllSixInputSides() {
        for (var input : Direction.values()) {
            assertEquals(1f, ShaftDrive.gearboxModifier(input,input));
            assertEquals(-1f, ShaftDrive.gearboxModifier(input,input.getOpposite()));
            for (var output : Direction.values()) {
                if (output.getAxis() == input.getAxis()) continue;
                var opposite = output.getOpposite();
                float face = ShaftDrive.gearboxModifier(input, output);
                assertEquals(-face, ShaftDrive.gearboxModifier(input, opposite));
                assertEquals(-face, ShaftDrive.gearboxModifier(input.getOpposite(), output));
                int axisSign = output.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
                assertEquals(input.getDirection() == Direction.AxisDirection.POSITIVE ? -1f : 1f, face * axisSign);
            }
        }
    }

    @Test void reducerAndScrewConvertSignedRpmIntoBoundedSolverUnits() {
        assertEquals(Math.PI / 12, ShaftDrive.targetSpeed(60, false, false), 1e-12);
        assertEquals(-Math.PI / 12, ShaftDrive.targetSpeed(60, false, true), 1e-12);
        assertEquals(-.25, ShaftDrive.targetSpeed(-60, true, false), 1e-12);
        assertEquals(.25, ShaftDrive.targetSpeed(-60, true, true), 1e-12);
        assertEquals(MechanicalBearingSystem.MAX_SPEED, ShaftDrive.targetSpeed(256, false, false));
        assertEquals(-MechanicalBearingSystem.MAX_LINEAR_SPEED, ShaftDrive.targetSpeed(-256, true, false));
        assertEquals(0, ShaftDrive.targetSpeed(Double.POSITIVE_INFINITY, true, false));
    }

    @Test void missingAndStoppedInputsBrakeBothJointKindsWithinTheUsualForceBudget() {
        var zero = new Vec3(0, 0, 0);
        for (boolean linear : new boolean[]{true, false}) {
            var fixed = new D6PhysicsBody().withMass(0);
            var driven = new D6PhysicsBody().withMass(10).withInertia(D6Mat3.diagonal(10, 10, 10));
            var kind = linear ? BodyJointConstraint.Kind.SLIDER : BodyJointConstraint.Kind.MOTOR;
            double previous = 0;
            for (double rpm : new double[]{256, 256, 256, 0, Double.NaN, Double.NaN}) {
                double target = ShaftDrive.targetSpeed(rpm, linear, false);
                double force = MechanicalBearingSystem.driveForce(target, linear, true);
                var cfg = new BodyJointConstraint.Config(kind, zero, zero, Quat.IDENTITY, Quat.IDENTITY,
                        -2, 2, target, force, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
                var joint = new BodyJointConstraint(fixed, driven, cfg, .05);
                for (int i = 0; i < 32; i++) joint.solve();
                double speed = (linear ? driven.linearVelocity() : driven.angularVelocity()).x();
                assertEquals(previous + (rpm > 0 ? .2 : -.2), speed, 1e-12);
                previous = speed;
            }
            assertEquals(0, previous, 1e-12);
            assertEquals(0, MechanicalBearingSystem.driveForce(0, linear, false));
        }
    }
}
