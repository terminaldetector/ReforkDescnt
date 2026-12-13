package com.terminaldetector.drmd.d6;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class D6PartialMassTest {
    private static final Vec3 CENTRE = new Vec3(4.5, -7.5, 3.5);
    private static final double EPS = 1e-10;

    @Test void singleHighBitHasItsOwnInertiaAtAltitude() {
        var point = new Vec3(-7.5, 523287.5, -11.5);
        var body = new D6MassProperties().addPartial(point, .08, Long.MIN_VALUE);
        assertEquals(.08 / 64, body.mass(), EPS);
        assertEquals(new Vec3(-7.125, 523287.875, -11.125), body.centreOfMass());
        matrix(D6Mat3.IDENTITY.scaled(body.mass() / 96), body.inertia());
        assertNotNull(body.inertia().inverse());
        body.removePartial(point, .08, Long.MIN_VALUE);
        assertEquals(0, body.mass());
        assertEquals(new Vec3(0, 0, 0), body.centreOfMass());
        assertEquals(D6Mat3.ZERO, body.inertia());
    }

    @Test void lowerHalfIsAUniformSlab() {
        var body = new D6MassProperties().addPartial(CENTRE, 6, 0xffff_ffffL);
        assertEquals(3, body.mass());
        assertEquals(CENTRE.plus(new Vec3(0, -.25, 0)), body.centreOfMass());
        // Solid cuboid with dimensions (1, .5, 1) and mass 3.
        matrix(D6Mat3.diagonal(.3125, .5, .3125), body.inertia());
    }

    @Test void opposedCubesRetainAllThreeProductsOfInertia() {
        // Two equal cubes at offsets ±(3,-3,1)/8 in x,y,z order.
        var body = new D6MassProperties().addPartial(CENTRE, 32, (1L << 11) | (1L << 52));
        assertEquals(1, body.mass());
        assertEquals(CENTRE, body.centreOfMass());
        var offsets = new D6Mat3(new Vec3(10, 9, -3), new Vec3(9, 10, 3), new Vec3(-3, 3, 18));
        matrix(offsets.scaled(1.0 / 64).plus(D6Mat3.IDENTITY.scaled(1.0 / 96)), body.inertia());
    }

    @Test void arbitraryCutsConserveMassCentreAndTensorAlongsideAnotherBlock() {
        var existing = new Vec3(-2.5, 8.5, -4.5);
        var base = new D6MassProperties().addBlock(existing, 2);
        var whole = new D6MassProperties().addBlock(existing, 2).addBlock(CENTRE, 1);
        var random = new Random(31);
        for (int i = 0; i < 100; i++) {
            long cut = i == 0 ? 0 : random.nextLong();
            var body = new D6MassProperties().addBlock(existing, 2).addPartial(CENTRE, 1, ~cut);
            var edited = new D6MassProperties().addBlock(existing, 2).addBlock(CENTRE, 1)
                    .removePartial(CENTRE, 1, cut);
            same(body, edited);
            body.addPartial(CENTRE, 1, cut);
            same(whole, body);
            body.removePartial(CENTRE, 1, -1L);
            same(base, body);
        }
    }

    @Test void rejectingAnInvalidTransferLeavesTheBodyUntouched() {
        var body = new D6MassProperties().addPartial(CENTRE, 1, 1L);
        var before = new D6MassProperties().addPartial(CENTRE, 1, 1L);
        assertThrows(IllegalArgumentException.class, () -> body.removePartial(CENTRE, 1, -1L));
        assertThrows(IllegalArgumentException.class, () -> body.removePartial(CENTRE, -1, 1L));
        assertThrows(IllegalArgumentException.class, () -> body.addPartial(CENTRE, Double.NaN, 1L));
        same(before, body);
    }

    private static void same(D6MassProperties a, D6MassProperties b) {
        assertEquals(a.mass(), b.mass(), EPS);
        assertEquals(0, a.centreOfMass().minus(b.centreOfMass()).length(), EPS);
        matrix(a.inertia(), b.inertia());
    }

    private static void matrix(D6Mat3 a, D6Mat3 b) {
        assertEquals(0, a.row0().minus(b.row0()).length(), EPS);
        assertEquals(0, a.row1().minus(b.row1()).length(), EPS);
        assertEquals(0, a.row2().minus(b.row2()).length(), EPS);
    }
}
