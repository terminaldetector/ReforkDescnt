package com.terminaldetector.drmd.world.store;

import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceHeightBandsTest {
    private static SurfaceRelief.HeightBands measure(int[] heights, boolean reverse) {
        var bands = new SurfaceRelief.HeightBands();
        for (int i = 0; i < heights.length; i++) {
            int index = reverse ? 255 - i : i;
            bands.add(index >> 4, index & 15, heights[index]);
        }
        return bands;
    }

    /** Independent four-layer walk excluding the below-world empty sentinel. */
    private static long walk(int[] heights, int bottom) {
        int peak = Arrays.stream(heights).max().orElseThrow();
        if (peak < bottom) return 0;
        int count = 0;
        int[] depth = new int[4];
        for (int i = 0; i < heights.length; i++) {
            if (peak == heights[i]) count++;
            int quadrant = (i >> 7) + 2 * ((i & 15) >> 3);
            for (int y = peak; y >= bottom && y > peak - 4 && y > heights[i]; y--) depth[quadrant]++;
        }
        if (count < 64) return 0;
        long result = 0;
        for (int i = 0; i < 4; i++) result |= (long)(depth[i] * 4) << (16 * i);
        return result;
    }

    @Test void onePassMatchesFourRowSurveyAtSectionSeamsAndBottom() {
        var random = new Random(4004);
        int[] heights = new int[256];
        for (int peak : new int[]{-64,-63,-62,-61,-16,0,1,16,17,159,160,161,523200}) {
            for (int pass = 0; pass < 40; pass++) {
                int bottom = Math.min(-64,peak);
                for (int i = 0; i < 256; i++) {
                    heights[i] = random.nextInt(100) < pass * 2 ? peak
                            : Math.max(bottom - 1,peak - 1 - random.nextInt(7));
                }
                heights[0] = Integer.MIN_VALUE;
                heights[255] = peak;
                long expected = walk(heights,bottom);
                assertEquals(expected,measure(heights,false).wholeBlockDetail(bottom));
                assertEquals(expected,measure(heights,true).wholeBlockDetail(bottom));
            }
        }
    }

    @Test void narrowCanopyNeedsNoPaletteWalkButSixtyFourthTopColumnEnablesDetail() {
        int[] heights = new int[256];
        Arrays.fill(heights, -65);
        Arrays.fill(heights, 193, 256, 80);
        assertFalse(measure(heights,false).hasCap());
        heights[192] = 80;
        var bands = measure(heights,false);
        assertTrue(bands.hasCap());
        assertEquals(walk(heights,-64),bands.wholeBlockDetail(-64));
        assertEquals(1024,SurfaceRelief.units(bands.wholeBlockDetail(-64),0));
    }
}
