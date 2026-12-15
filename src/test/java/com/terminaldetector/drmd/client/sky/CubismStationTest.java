package com.terminaldetector.drmd.client.sky;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubismStationTest {
    @Test void readinessIsIndependentAcrossFloorsAndClearedOnDeparture(){
        var c=new CubismStationCoverage(128,74,-88);
        // Lower and upper layers of the same dish, with the bottom mesh missing.
        int x=8,z=-7,y=8;
        c.sample(x,y,z,3,(u,v,w)->u==x && v==y && w==z);
        int row=(y-c.y0)*9+z-c.z0;
        assertEquals(1<<(x-c.x0),(int)c.rows[row]);
        assertEquals(0,c.rows[row-9]);
        assertEquals(0,c.rows[row+1]);
        c.sample(x+100,y,z,3,(u,v,w)->fail("distant slots wrap to unrelated columns"));
        for(float value:c.rows)assertEquals(0,value);
    }

    @Test void allAnchorAlignmentsFitTheShaderMask(){
        for(int anchor=-16;anchor<=0;anchor++){
            var c=new CubismStationCoverage(anchor,anchor,anchor);
            assertTrue(((anchor+140)>>4)-c.x0<CubismStationCoverage.NX);
            assertTrue(((anchor+90)>>4)-c.y0<CubismStationCoverage.NY);
            assertTrue(((anchor+64)>>4)-c.z0<CubismStationCoverage.NZ);
            c.sample(0,0,0,32,(x,y,z)->true);
            for(float row:c.rows)assertEquals((1<<CubismStationCoverage.NX)-1,(int)row);
        }
    }

    @Test void mergedPierHasNativeBoundsOutwardNormalsAndNoBuriedFaces(){
        // Full 281-block width needs nine bits, even if most actual quads are small.
        var mesh=CubismStationVoxels.build((x,y,z)->(byte)(y==0&&Math.abs(z)<=1?1:0));
        assertEquals(6,mesh.quads());
        var p=new float[4][3];
        int[] index={0};
        mesh.emit((x,y,z,c)->{
            assertEquals(123,c);
            p[index[0]++%4]=new float[]{x,y,z};
            if(index[0]%4!=0)return;
            int axis=-1;
            for(int i=0;i<3;i++)if(p[0][i]==p[1][i]&&p[1][i]==p[2][i])axis=i;
            assertTrue(axis>=0);
            assertEquals(new float[]{140.5f,.5f,1.5f}[axis],Math.abs(p[0][axis]));
            int a=(axis+1)%3,b=(axis+2)%3;
            float cross=(p[1][a]-p[0][a])*(p[2][b]-p[0][b])-(p[1][b]-p[0][b])*(p[2][a]-p[0][a]);
            assertTrue(cross*p[0][axis]>0);
        },new int[]{0,123});
        assertEquals(24,index[0]);
    }
}
