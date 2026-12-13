package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridLightingTest {
    @Test void packedLightIsBitExactWithIndependentTrilinearChannelsAtAllQuarterSites() {
        var random=new java.util.Random(393207);
        for (int trial=0;trial<64;trial++) {
            int[] samples=new int[27];
            for(int i=0;i<27;i++) samples[i]=random.nextInt()&0x00ff00ff;
            var lighting=new HybridLighting((x,y,z)->samples[(y+1)*9+(z+1)*3+x+1]);
            int[] sky=new int[8], block=new int[8];
            for (int i=0;i<8;i++) {
                int origin=(i&1)+((i&2)>>1)*3+(i>>2)*9;
                for (int offset:new int[]{0,1,3,4,9,10,12,13}) {
                    int packed=samples[origin+offset];
                    sky[i]=Math.max(sky[i],packed>>>16);
                    block[i]=Math.max(block[i],packed&255);
                }
            }
            for (int x=0;x<=4;x++) for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) {
                var p=new Point(x*.25,y*.25,z*.25);
                int reference=(interpolate(sky,p)<<16)|interpolate(block,p);
                assertEquals(reference,lighting.light(p));
            }
        }
    }

    private static int interpolate(int[] values,Point p) {
        double sum=0;
        for (int i=0;i<8;i++)
            sum+=values[i]*((i&1)==0?1-p.x():p.x())*((i&4)==0?1-p.y():p.y())*((i&2)==0?1-p.z():p.z());
        return (int)Math.round(sum);
    }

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
