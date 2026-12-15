package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.world.access.CubicAvailability.Backend;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.compat.DistantHorizonsCompat.Coverage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistantHorizonsCompatTest {
    @Test
    void horizontalConfigIsAChunkRadiusAndMissingValuesStayUnknown() {
        assertEquals(1536,DistantHorizonsCompat.horizontalBlocks(96));
        assertEquals(6144,DistantHorizonsCompat.horizontalBlocks(384));
        assertEquals(-1,DistantHorizonsCompat.horizontalBlocks(Integer.MAX_VALUE));
        assertEquals(-1,DistantHorizonsCompat.horizontalBlocks(0));
        assertEquals(-1,DistantHorizonsCompat.horizontalBlocks(-1));
        assertEquals(-1,DistantHorizonsCompat.horizontalBlocks(null));
        assertEquals(-1,DistantHorizonsCompat.horizontalViewDistance(null));
    }

    @Test
    void lodVerticalRadiusIsIndependentOfTheNearCubeProvider() {
        assertEquals(CUBIC, DistantHorizonsCompat.classify(Backend.NATIVE_CUBIC, 48));
        assertEquals(1536, DistantHorizonsCompat.verticalBlocks(96, 6144));
        assertEquals(6144, DistantHorizonsCompat.verticalBlocks(0, 6144));
        assertEquals(-1, DistantHorizonsCompat.verticalBlocks(0, -1));
        assertEquals(-1, DistantHorizonsCompat.verticalBlocks(null, 6144));
        assertEquals(-1, DistantHorizonsCompat.verticalLodDistance(null));
    }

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
