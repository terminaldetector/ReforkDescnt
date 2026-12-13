package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanetCoastTest {
    @Test void everyScaleHasDryAccessAndAnOpenBay() {
        for (var scale : PlanetScale.values()) for (long s = 0; s < 64; s++) {
            long seed = s * 0x9e3779b97f4a7c15L;
            for (int i=0; i<=256; i+=4) {
                assertTrue(height(scale, i, 8, seed) >= 0);
                if (i<=160) assertTrue(height(scale,256,i,seed) >= 0);
            }
            assertTrue(height(scale,8,-120,seed)<-10);
            // The blended float can differ by several ULP. The generated block must be exact.
            double pad = height(scale,8,8,seed);
            assertEquals(4.5, pad, 8 * Math.ulp(4.5));
            assertEquals(68, (int)Math.floor(64 + pad));
        }
    }

    private double height(PlanetScale scale,int x,int z,long seed) {
        return PlanetCoast.height(scale,x,64,z,scale.depth(x,64,z),seed);
    }

    @Test void continentFieldIsRadiallyContinuousAcrossTheEquatorAndVariesPerSeed() {
        var scale=PlanetScale.REALISM;
        int r=scale.earthRadius(), cy=scale.earthCenterY();
        int land=0, total=8192;
        for (int i=0; i<total; i++) {
            double v=1-2.0*(i+.5)/total, radial=Math.sqrt(1-v*v), a=i*2.399963229728653;
            double u=radial*Math.cos(a),w=radial*Math.sin(a);
            double h=PlanetCoast.height(scale,r*u,cy+r*v,r*w,0,13);
            if(h>=-1) land++;
            assertEquals(h, PlanetCoast.height(scale,(r-25)*u,cy+(r-25)*v,(r-25)*w,25,13),1e-8);
        }
        assertTrue(land > total*.23 && land < total*.37);
        assertNotEquals(height(scale,5200,91,100),height(scale,5200,91,101));
    }

    @Test void waterCannotDrainOffTheSouthOrEquatorIntoVacuum() {
        for (var scale:PlanetScale.values()) {
            int y = 65 - scale.earthDiameter(), r = scale.earthRadius() - 1;
            int cy=scale.earthCenterY();
            assertTrue(PlanetCoast.crossesSea(scale,0,y,0,0,y-1,0));
            assertTrue(PlanetCoast.crossesSea(scale,r,cy,0,r+1,cy,0));
            assertFalse(PlanetCoast.crossesSea(scale,0,62,0,0,61,0));
            assertFalse(PlanetCoast.crossesSea(scale,0,108,0,0,107,0));
        }
    }
}
