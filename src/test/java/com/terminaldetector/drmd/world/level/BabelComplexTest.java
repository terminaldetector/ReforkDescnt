package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static com.terminaldetector.drmd.world.level.BabelComplex.*;
import static org.junit.jupiter.api.Assertions.*;

class BabelComplexTest {
    @Test void savedNoiseSelectsOnlyOneBeltCrossing() {
        for (var scale:PlanetScale.values()) {
            var a=site(scale,0);
            var b=site(scale,1);
            assertEquals(-a.x(),b.x());
            assertEquals(3840, Math.abs(a.x()));
            assertFalse(b.reserve(a.x(),a.y(),a.z()));
            assertEquals(a,site(scale,0));
            assertTrue(a.bottomY()>scale.minY());
            assertTrue(a.topY()<3300);
            assertEquals(2688,a.topY()-a.y());
            assertEquals(448,a.y()-a.bottomY());
            assertTrue(scale.depth(a.x(),a.bottomY(),a.z())>380);
        }
    }

    @Test void cityStreetWellsAndMainShaftConnectToDecks() {
        Site s=site(PlanetScale.REALISM,1);
        for (int r=33;r<=608;r++) {
            assertNotEquals(Cell.AIR,s.cell(s.x(),s.y(),r));
            for (int h=1;h<=24;h++) assertEquals(Cell.AIR,s.cell(s.x(),s.y()+h,r));
        }
        for (int h=-127;h<=8;h++) assertEquals(Cell.AIR,s.cell(s.x()+8,s.y()+h,480));
        for (int r=0;r<=480;r++) assertEquals(Cell.AIR,s.cell(s.x()+8,s.y()-120,r));
        for (int h=-DEPTH+5;h<=HEIGHT;h++)
            assertEquals(Cell.AIR,s.cell(s.x()+12,s.y()+h,12));
        assertEquals(Cell.POWER,s.cell(s.x()+128,s.y()+2,24));
        assertEquals(Cell.INDICATOR,s.cell(s.x()+128,s.y()+3,24));
        assertEquals(Cell.WORKBENCH,s.cell(s.x()+125,s.y()+1,24));
        assertEquals(Cell.SERVICE,s.cell(s.x()+125,s.y()-63,24));
        assertEquals(Cell.AIR,s.cell(s.x()+301,s.y()+300,0));
        assertEquals(Cell.DECK,s.cell(s.x()+40,s.topY(),0));
    }

    @Test void interpolationCannotErasePlannedMaterial() {
        var random=new Random(9348);
        for (var scale:PlanetScale.values()) {
            var s=site(scale,random.nextLong());
            int count=0;
            for (int i=0;i<30_000;i++) {
                int span=i%2==0?307:750;
                int x=s.x()+random.nextInt(-span,span+1),z=random.nextInt(-span,span+1);
                int y=s.y()+random.nextInt(-DEPTH,i%2==0?HEIGHT+1:245);
                var cell=s.cell(x,y,z);
                if (cell==null || cell==Cell.AIR) continue;
                count++;
                for(int a=x&~3;a<=x+3;a+=4)
                    for(int b=y&~7;b<=y+7;b+=8)
                        for(int c=z&~3;c<=z+3;c+=4) {
                            if(!candidate(a,b,c)||!s.reserve(a,b,c))
                                fail("Missing corner "+a+","+b+","+c+" of "+cell+" at "+x+","+y+","+z);
                        }
            }
            assertTrue(count>1000);
        }
    }
}
