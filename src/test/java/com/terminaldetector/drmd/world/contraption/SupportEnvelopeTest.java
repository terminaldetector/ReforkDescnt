package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.world.geometry.HybridCellRaster;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SupportEnvelopeTest {
    @Test void everyRasterFaceIsCoveredWhenGravityFlips() {
        for (int origin : new int[]{-523287,-17,-1,0,16,523287}) {
            for (int sign : new int[]{1,-1}) {
                double limit = SupportEnvelope.signedLimit(origin, sign);
                double largest = Double.NEGATIVE_INFINITY;
                for (int i=0; i<=HybridCellRaster.SIZE; i++) {
                    double face = (origin + HybridCellRaster.MIN + i * HybridCellRaster.PITCH) * sign;
                    assertTrue(face <= limit);
                    largest = Math.max(largest, face);
                }
                assertEquals(largest, limit);
            }
        }
    }
}
