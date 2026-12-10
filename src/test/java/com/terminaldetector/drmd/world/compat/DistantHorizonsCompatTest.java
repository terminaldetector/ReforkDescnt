package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.world.access.CubicAvailability.Backend;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.compat.DistantHorizonsCompat.Coverage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistantHorizonsCompatTest {
    @Test
    void onlyNativeWorldWithAnActiveCubicExtensionGetsVolumeCoverage() {
        assertEquals(CUBIC, DistantHorizonsCompat.classify(Backend.NATIVE_CUBIC, 128));
        assertEquals(SURFACE, DistantHorizonsCompat.classify(Backend.NATIVE_CUBIC, -1));
        assertEquals(SURFACE, DistantHorizonsCompat.classify(Backend.NATIVE_CUBIC, 0));
        assertEquals(SURFACE, DistantHorizonsCompat.classify(Backend.STOCK, 128));
        assertEquals(NONE, DistantHorizonsCompat.classify(Backend.UNSUPPORTED, 128));
    }

    @Test
    void onlyTheCompatibleApiMajorAndMinimumMinorAreAccepted() {
        assertTrue(DistantHorizonsCompat.supportsApi(7, 2));
        assertTrue(DistantHorizonsCompat.supportsApi(7, 3));
        assertFalse(DistantHorizonsCompat.supportsApi(7, 1));
        assertFalse(DistantHorizonsCompat.supportsApi(8, 0));
    }
}
