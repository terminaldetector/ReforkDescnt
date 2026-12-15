package com.terminaldetector.drmd.client.render.terrain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChipUvTest {
    @Test void eachExteriorSideRestoresTheFullAtlasTileExactlyOnce(){
        for(int side=0;side<6;side++){
            int seen=0,exterior=0;
            for(int bit=0;bit<64;bit++){
                if(ChipUv.interior(bit,side))continue;
                exterior++;
                int loU=4,loV=4,hiU=0,hiV=0;
                for(int corner=0;corner<8;corner++){
                    int uv=ChipUv.grid(bit,side,corner);
                    loU=Math.min(loU,uv&7);hiU=Math.max(hiU,uv&7);
                    loV=Math.min(loV,uv>>3);hiV=Math.max(hiV,uv>>3);
                }
                assertEquals(1,hiU-loU);
                assertEquals(1,hiV-loV);
                seen|=1<<(loU+loV*4);
            }
            assertEquals(16,exterior);
            assertEquals(0xffff,seen);
        }
    }

    @Test void windingAndRotatedAtlasFollowTheOriginalFace(){
        int[] data=new int[32];
        for(int side=0;side<6;side++){
            int a=side<4?0:2,b=side<2?2:1;
            for(int i=0;i<4;i++){
                float x=i&1,y=i>>1;
                data[8*i+a]=Float.floatToRawIntBits(x);
                data[8*i+b]=Float.floatToRawIntBits(y);
                data[8*i+4]=Float.floatToRawIntBits(.25f+.125f*y);
                data[8*i+5]=Float.floatToRawIntBits(.5f-.125f*x);
            }
            float[] point=new float[2];
            for(int bit=0;bit<64;bit++)for(int corner=0;corner<8;corner++){
                float x=((bit&3)+(corner&1))*.25f;
                float y=((bit>>>4)+(corner>>>1&1))*.25f;
                float z=((bit>>>2&3)+(corner>>>2&1))*.25f;
                int uv=ChipUv.grid(bit,side,corner);
                assertTrue(ChipUv.baked(data,side,uv,point,0));
                assertEquals(.25f+.125f*(side<2?z:y),point[0]);
                assertEquals(.5f-.125f*(side<4?x:z),point[1]);
            }
        }
    }

    @Test void fallbackUsesCubeAllProjectionAndRejectsIncompleteQuads(){
        int[] expected={32,0,36,32,32,36};
        for(int side=0;side<6;side++){
            assertEquals(expected[side],ChipUv.grid(0,side,0));
            assertFalse(ChipUv.baked(new int[32],side,0,new float[2],0));
        }
    }
}
