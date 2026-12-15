package com.terminaldetector.drmd.world.compat;

import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubicGenerationWindowTest {
    private enum Stage { NOISE, TERRAIN, DECORATED }
    private final Integer[] sections = new Integer[64706];
    private int min, max, probes;
    public int windowMinIndex() { return min; }
    public int windowMaxIndex() { return max; }
    public Integer overlaySection(int index) {
        assertTrue(index >= min && index <= max);
        probes++;
        return sections[index];
    }

    @Test void generatedWindowMatchesFullScanIncludingEmptyOverlays() {
        var height = CubicScratchHeight.bind(MethodHandles.lookup(), CubicSendWindow.BCC_VERSION, Integer.class, i -> i == 0);
        var random = new Random(7016);
        for (int base : new int[]{0, 5179, 32000, sections.length - 10}) {
            min = base;
            max = base + 9;
            for (int iteration = 0; iteration < 30; iteration++) {
                Arrays.fill(sections, null);
                for (int i = min; i <= max; i++)
                    if (iteration != 0 && random.nextBoolean()) sections[i] = random.nextInt(2);
                int expected = sections.length - 1;
                while (expected >= 0 && (sections[expected] == null || sections[expected] == 0)) expected--;
                probes = 0;
                assertEquals(expected, height.highest(this));
                assertTrue(probes <= 10);
            }
        }
    }

    @Test void unknownProviderAndUninitializedWindowFallBack() {
        assertNull(CubicScratchHeight.bind(MethodHandles.lookup(), "other", Integer.class, i -> false));
        assertNull(CubicScratchHeight.bind(MethodHandles.lookup(), CubicSendWindow.BCC_VERSION, Long.class, i -> false));
        var height = CubicScratchHeight.bind(MethodHandles.lookup(), CubicSendWindow.BCC_VERSION, Integer.class, i -> false);
        assertEquals(CubicScratchHeight.UNAVAILABLE, height.highest(this));
    }

    @Test void readinessCannotPassToADifferentStageCubeOrPass() {
        var ready = new CubicReadyNeighbours();
        ready.begin();
        for (int i = -9000; i < 9000; i++) {
            ready.remember(i, Stage.TERRAIN, 1);
            assertTrue(ready.ready(i, Stage.TERRAIN, 2));
            assertFalse(ready.ready(i, Stage.NOISE, 1));
            assertFalse(ready.ready(i + 1, Stage.TERRAIN, 1));
            assertFalse(ready.ready(i, Stage.TERRAIN, 0));
            assertFalse(ready.ready(i, Stage.TERRAIN, 7));
        }
        ready.end();
        assertFalse(ready.ready(8999, Stage.TERRAIN, 1));
        ready.begin();
        assertFalse(ready.ready(8999, Stage.TERRAIN, 1));
    }
}
