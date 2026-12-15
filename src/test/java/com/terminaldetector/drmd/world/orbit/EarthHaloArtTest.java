package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.PlanetScale;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EarthHaloArtTest {
    @Test void sectorsHaveDifferentSilhouettesAndClearApproaches() {
        for (int i=0;i<EarthHalo.SECTORS;i++) {
            assertEquals(i>0,HaloWorks.ruined(i));
            assertFalse(HaloWorks.parts(i).isEmpty());
            for (int j=0;j<i;j++) assertNotEquals(HaloWorks.parts(j),HaloWorks.parts(i));
            for (var scale: PlanetScale.values()) {
                var approach=EarthHalo.approach(scale,i);
                assertTrue(EarthHalo.deck(scale,approach.getX(),approach.getZ()));
                assertNull(HaloWorks.at(i,0,approach.getY()-EarthHalo.deckY(scale),
                        approach.getZ()-EarthHalo.centerZ(scale,i)));
            }
        }
        assertTrue(HaloWorks.towerTop(1,1,-1)>HaloWorks.towerTop(1,-1,1));
        assertTrue(HaloWorks.coreTop(2,0,0)<HaloWorks.coreTop(3,0,0));
        assertTrue(HaloWorks.towerTop(3,1,-1)<HaloWorks.towerTop(3,1,1));
    }

    @Test void oneActiveArcAndThreeRuinArcsHaveIndependentGaps() {
        assertEquals(4,EarthHalo.SECTORS);
        assertEquals(1000,EarthHalo.WIDTH);
        for(var scale:PlanetScale.values()) {
            int radius=EarthHalo.radius(scale);
            for(int i=0;i<4;i++) {
                double a=i*Math.PI*.5;
                assertEquals(Math.round(Math.cos(a)*radius),EarthHalo.centerX(scale,i));
                assertEquals(Math.round(Math.sin(a)*radius),EarthHalo.centerZ(scale,i));
                assertEquals(i,EarthHalo.sector(a));
                assertEquals(i,EarthHalo.sector(a-2*Math.PI));
                double limit=EarthHalo.halfArc(i);
                assertTrue(limit<Math.PI/4);
                for(int side:new int[]{-1,1}) {
                    double inside=a+side*(limit-.002), outside=a+side*(limit+.002);
                    assertTrue(EarthHalo.deck(scale,(int)Math.round(radius*Math.cos(inside)),(int)Math.round(radius*Math.sin(inside))));
                    assertFalse(EarthHalo.deck(scale,(int)Math.round(radius*Math.cos(outside)),(int)Math.round(radius*Math.sin(outside))));
                }
            }
        }
        assertTrue(HaloWorks.parts(2).stream().anyMatch(p -> p.skin()==HaloWorks.Skin.AMBER));
        assertTrue(HaloWorks.parts(3).stream().anyMatch(p -> p.skin()==HaloWorks.Skin.RADIATOR));
    }

    @Test void liftConnectsToFourDistinctWings() {
        var wings=EnumSet.noneOf(HaloWorks.Skin.class);
        for (int side:new int[]{-1,1}) for(int axis=0;axis<2;axis++) {
            for(int u=29;u<=125;u++) {
                int x=axis==0?side*u:0,z=axis==1?side*u:0;
                var floor=HaloWorks.at(0,x,HaloWorks.WALK,z);
                assertNotNull(floor);
                assertSame(floor,HaloWorks.at(0,x,HaloWorks.WALK+3,z));
                if(u<92) assertEquals(HaloWorks.Skin.WALKWAY,floor.skin());
                else wings.add(floor.skin());
            }
        }
        assertEquals(EnumSet.of(HaloWorks.Skin.FABRICATION,HaloWorks.Skin.GARDEN,
                HaloWorks.Skin.ARCHIVE,HaloWorks.Skin.POWER),wings);
        for(int x=-191;x<=-62;x++) assertNull(HaloWorks.at(0,x,102,0));
    }

    @Test void farMeshAndIndexedBlocksAgreeAcrossInterpolationBoundaries() {
        for(int i=0;i<EarthHalo.SECTORS;i++) {
            List<HaloWorks.Part> parts=HaloWorks.parts(i);
            for(var p:parts) {
                assertTrue(p.x0()<=p.x1() && p.h0()<=p.h1() && p.z0()<=p.z1());
                for(int x:new int[]{p.x0(),p.x1()}) for(int z:new int[]{p.z0(),p.z1()})
                    for(int h:new int[]{p.h0(),p.h1()}) {
                        var expected=parts.stream().filter(b -> b.contains(x,h,z)).reduce((a,b)->b).orElseThrow();
                        assertSame(expected,HaloWorks.at(i,x,h,z));
                        for(var scale:PlanetScale.values()) {
                            int wx=x+EarthHalo.centerX(scale,i),wy=h+EarthHalo.deckY(scale),wz=z+EarthHalo.centerZ(scale,i);
                            for(int a=wx&~3;a<=wx+3;a+=4) for(int b=wy&~7;b<=wy+7;b+=8)
                                for(int c=wz&~3;c<=wz+3;c+=4) {
                                    assertTrue(EarthHalo.candidate(scale,a,b,c));
                                    assertTrue(EarthHalo.reserve(scale,a,b,c));
                                }
                        }
                    }
            }
        }
    }
}
