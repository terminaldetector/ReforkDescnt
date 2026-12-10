package com.terminaldetector.drmd.client.sky;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class LunarFaceHandoffTest {
    @Test
    void transfersOnlyTheReadyPatchAndRestoresItAfterUnload() {
        var face = new LunarFaceHandoff.Rect(1024, -35_000, 71_024, 35_000);
        var window = LunarFaceHandoff.near(face, 2058, -8, 10_064 - 10_025, 96);
        assertNotNull(window);

        var patches = LunarFaceHandoff.fallback(face, window, (u, v) -> u == 128 && v == -1);
        assertEquals(0, covering(patches, 2058, -8));
        assertEquals(1, covering(patches, 2068, -8));
        assertEquals(1, covering(patches, 2058, -17));
        assertEquals(1, covering(patches, 64_000, 8_000));
        assertEquals(area(face) - 16 * 16, patches.stream().mapToLong(LunarFaceHandoffTest::area).sum());

        assertEquals(List.of(face), LunarFaceHandoff.fallback(face, window, (u, v) -> false));
    }

    @Test
    void clipsSignedSectionsExactlyToTheHalfOpenFace() {
        var face = new LunarFaceHandoff.Rect(-21, -19, 35, 38);
        var window = LunarFaceHandoff.near(face, -20.9, -18.9, -18, 96);
        assertNotNull(window);
        var patches = LunarFaceHandoff.fallback(face, window, (u, v) -> u == -2 && v == -2);

        for (int u = -22; u <= 35; u++) {
            for (int v = -20; v <= 38; v++) {
                boolean inside = u >= -21 && u < 35 && v >= -19 && v < 38;
                boolean ready = u < -16 && v < -16;
                assertEquals(inside && !ready ? 1 : 0, covering(patches, u, v));
            }
        }
    }

    @Test
    void boundsWorkAtLargeAltitudeAndRespectsTangentialDistance() {
        var face = new LunarFaceHandoff.Rect(10_064, -35_000, 80_064, 35_000);
        assertNull(LunarFaceHandoff.near(face, 80_168, 0, 3, 96));
        var window = LunarFaceHandoff.near(face, 79_999, -101, 3, 96);
        assertNotNull(window);
        var probes = new AtomicInteger();
        LunarFaceHandoff.fallback(face, window, (u, v) -> {
            probes.incrementAndGet();
            return true;
        });
        assertEquals(49, probes.get());
    }

    private static long covering(List<LunarFaceHandoff.Rect> patches, int u, int v) {
        return patches.stream().filter(patch -> u >= patch.minU() && u < patch.maxU()
                && v >= patch.minV() && v < patch.maxV()).count();
    }

    private static long area(LunarFaceHandoff.Rect rect) {
        return (long) (rect.maxU() - rect.minU()) * (rect.maxV() - rect.minV());
    }
}
