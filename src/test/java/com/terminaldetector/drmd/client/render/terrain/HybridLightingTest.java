package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridLightingTest {
    @Test void sharedEdgesRetainBothChannelsEvenWhenTheOwnerIsCompletelyDark() {
        HybridLighting.Sampler sample = (x,y,z) -> y!=1 ? 0 : x==0 ? 0xe00000 : x==1 ? 0x00a0 : 0;
        var left = new HybridLighting(sample);
        var right = new HybridLighting((x,y,z) -> sample.light(x+1,y,z));
        for (int z=0;z<=4;z++) {
            int light=left.light(new Point(1,1,z*.25));
            assertEquals(0xe000a0,light);
            assertEquals(light,right.light(new Point(0,1,z*.25)));
        }
    }

    @Test void darkSamplesAreCachedAndSubdividingAQuarterPatchNeverRepeatsWorldQueries() {
        int[] reads={0};
        var dark = new HybridLighting((x,y,z) -> { reads[0]++; return 0; });
        for(int x=0;x<=4;x++) for(int y=0;y<=4;y++) for(int z=0;z<=4;z++)
            assertEquals(0,dark.light(new Point(x*.25,y*.25,z*.25)));
        assertEquals(27,reads[0]);
        double n=Math.sqrt(.5);
        assertEquals(0xcccccc,HybridLighting.shade(0xffffff,n,n,0));
        assertEquals(0x704028,HybridLighting.shade(0x704028,0,1,0));
    }
}
