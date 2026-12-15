package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolarIceTest {
    private static final PlanetScale SCALE = PlanetScale.REALISM;
    private static final int SEA = 0x103662;

    @Test void bothSurveyViewsLookInwardAtIceOnEveryScale() {
        assertEquals(96, PlanetCoast.iceView(SCALE,true).getY());
        assertEquals(-255968, PlanetCoast.iceView(SCALE,false).getY());
        for (var scale : PlanetScale.values()) for (boolean north : new boolean[]{true,false}) {
            var view = PlanetCoast.iceView(scale,north);
            int z = view.getZ();
            assertTrue(view.getY() > scale.minY());
            assertTrue(scale.depth(0,view.getY(),z) <= -48);
            for (long seed : new long[]{0,1,-23,0x827b37f051371ac1L}) {
                boolean found = false;
                for (int i = 0; i < 54; i++) {
                    int y = view.getY() + (north ? -i : i);
                    double d = scale.depth(0,y,z);
                    double h = PlanetCoast.height(scale,0,y,z,d,seed);
                    var layer = PlanetCoast.ice(scale,0,y,z,d,h,seed);
                    double below = d+Math.max(-PlanetCoast.SEA_DEPTH,h);
                    if (below < 0) {
                        assertEquals(PolarIce.NONE,layer);
                        continue;
                    }
                    if (below == 0) continue;
                    assertNotEquals(PolarIce.NONE,layer);
                    double distance = scale.earthRadius()-d;
                    int tint = PlanetCoast.polarTint(scale,seed,0,(y-scale.earthCenterY())/distance,
                            z*scale.earthRadius()/distance,h,SEA);
                    assertEquals(layer.colour,tint);
                    found=true;
                    break;
                }
                assertTrue(found);
            }
        }
    }

    @Test void seaIceHasLiquidBelowItAndTheSouthernSheetHasABlueBase() {
        for (int seed=0;seed<8;seed++) {
            assertEquals(PolarIce.PACKED,PolarIce.at(SCALE,seed,0,.99987,2048,-24,3));
            assertEquals(PolarIce.NONE,PolarIce.at(SCALE,seed,0,.99987,2048,-24,9));
            assertEquals(PolarIce.SNOW,PolarIce.at(SCALE,seed,0,-1,0,18,.5));
            assertEquals(PolarIce.PACKED,PolarIce.at(SCALE,seed,0,-1,0,18,6));
            assertEquals(PolarIce.BLUE,PolarIce.at(SCALE,seed,0,-1,0,18,20));
            assertEquals(PolarIce.NONE,PolarIce.at(SCALE,seed,0,-1,0,18,33));
        }
    }

    @Test void openWaterAndTemperateSitesRemainClear() {
        for (var scale : PlanetScale.values()) for (int seed=0;seed<2;seed++) {
            int x=BabelComplex.site(scale,seed).x();
            for (int z=-2048;z<=0;z+=64)
                assertEquals(SEA,PlanetCoast.polarTint(scale,seed,x,1,z,-24,SEA));
            assertEquals(SEA,PlanetCoast.polarTint(scale,seed,8,1,-120,-15,SEA));
            assertEquals(SEA,PlanetCoast.polarTint(scale,seed,scale.earthRadius(),0,0,36,SEA));
            assertEquals(PolarIce.NONE,PlanetCoast.ice(scale,0,2048,0,scale.depth(0,2048,0),12,seed));
        }
    }

    @Test void packEdgeVariesAcrossLongitudesAndRetainsItsSeed() {
        int frozen=0,changed=0;
        double latitude=.94, horizontal=SCALE.earthRadius()*Math.sqrt(1-latitude*latitude);
        for (int i=0; i<128; i++) {
            double a=i*Math.PI/64, x=horizontal*Math.cos(a), z=horizontal*Math.sin(a);
            int first=PlanetCoast.polarTint(SCALE,111,x,latitude,z,-15,SEA);
            if (first!=SEA) frozen++;
            if (first!=PlanetCoast.polarTint(SCALE,222,x,latitude,z,-15,SEA)) changed++;
            assertEquals(first,PlanetCoast.polarTint(SCALE,111,x,latitude,z,-15,SEA));
        }
        assertTrue(frozen>0 && frozen<128);
        assertTrue(changed>0);
    }
}
