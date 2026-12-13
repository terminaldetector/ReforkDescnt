package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlAARotation;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BodyLandingTest {
    @Test void rotateEachMicrovoxelThroughEveryProperCubeOrientation() {
        for (var turn : ImmPtlAARotation.values()) {
            long seen = 0;
            for (int i = 0; i < 64; i++) {
                var original = new CellSnapshot(1L << i, 31, -79);
                var turned = BodyLanding.rotate(original, turn);
                assertEquals(1, Long.bitCount(turned.mask()));
                assertEquals(0, seen & turned.mask());
                seen |= turned.mask();
                assertEquals(original, BodyLanding.rotate(turned, turn.getInverse()));
            }
            assertEquals(MicroGrid.FULL, seen);
        }
    }

    @Test void rollMapsPositiveXOntoPositiveYAndPreservesTheCutReceipt() {
        var source = new CellSnapshot(MicroGrid.build((x,y,z) -> x == 3 && z > 0), 123, 45);
        var landed = BodyLanding.rotate(source, ImmPtlAARotation.SOUTH_ROT90);
        assertEquals(new CellSnapshot(MicroGrid.build((x,y,z) -> y == 3 && z > 0), 123, 45), landed);
    }
}
