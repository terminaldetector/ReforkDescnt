package com.terminaldetector.drmd.world.compat;

import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubicDhFlowTest {
    private static final AtomicInteger QUEUED = new AtomicInteger();
    private static final String DH = "3.3.4+cubic.1";
    private static CubicDhFlow bind() {
        return CubicDhFlow.bind(MethodHandles.lookup(), CubicSendWindow.BCC_VERSION, DH);
    }

    @Test void incompatibleBuildOrMissingFieldFallsBack() {
        assertNull(CubicDhFlow.bind(MethodHandles.lookup(), "0.1.2", DH));
        assertNull(CubicDhFlow.bind(MethodHandles.lookup(), CubicSendWindow.BCC_VERSION, "3.3.4"));
        assertNull(CubicDhFlow.bind(MethodHandles.lookup().in(String.class), CubicSendWindow.BCC_VERSION, DH));
    }

    @Test void followsLiveQueueInBothDirections() {
        CubicDhFlow flow = bind();
        for (int depth : new int[] {0, 8, 9, 24, 25, 48, 49, 255, 256, 257, 20, 0}) {
            QUEUED.set(depth);
            assertEquals(depth >= 256, flow.saturated());
            assertEquals(depth <= 8 ? 6 : depth <= 24 ? 12 : depth <= 48 ? 24 : 40, flow.quietTicks());
        }
    }

    @Test void ranksPreservePlayerDistanceAndTies() {
        CubicDhFlow flow = bind();
        Random r = new Random(6416);
        for (int n : new int[] {10, 255, 256, 2048, 4096, 4097}) {
            long[] ranks = new long[n];
            for (int i = 0; i < n; i++) ranks[i] = ((long)r.nextInt(130) << 32) | i;
            long[] expected = ranks.clone();
            boolean grouped = flow.order(ranks);
            assertEquals(n >= 256 && n <= 4096, grouped);
            if (grouped) Arrays.sort(expected);
            assertArrayEquals(expected, ranks);
        }
    }
}
