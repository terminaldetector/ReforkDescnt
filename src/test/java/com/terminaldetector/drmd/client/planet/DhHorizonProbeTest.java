package com.terminaldetector.drmd.client.planet;

import org.junit.jupiter.api.Test;
import java.nio.FloatBuffer;
import static org.junit.jupiter.api.Assertions.*;

class DhHorizonProbeTest {
    @Test void emptySkyAndMalformedDepthCanNeverBecomeDistantTerrain() {
        var values=FloatBuffer.wrap(new float[]{1, 1, Float.NaN,Float.POSITIVE_INFINITY,-.1f,1.1f});
        assertEquals(new DhHorizonProbe.Sample(0,-1,0,0,0),DhHorizonProbe.measure(values,1,-1,-2,false));
    }
    @Test void ordinaryAndReversedProjectionCountOnlyMeasuredDistances() {
        // Infinite perspective, near=1, exact powers of two in a float attachment.
        var normal=FloatBuffer.wrap(new float[]{1,0,1-1f/1024,1-1f/8192,1-1f/16384});
        var reversed=FloatBuffer.wrap(new float[]{0,1,1f/1024,1f/8192,1f/16384});
        var expected=new DhHorizonProbe.Sample(4,16384,3,2,1);
        assertEquals(expected,DhHorizonProbe.measure(normal,1,-1,-2,false));
        assertEquals(expected,DhHorizonProbe.measure(reversed,0,0,1,true));
        assertEquals(new DhHorizonProbe.Sample(4,-1,0,0,0),DhHorizonProbe.measure(normal,1,-1,Float.NaN,false));
    }
}
