package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.PlanetScale;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.orbit.CitadelPier.*;
import static org.junit.jupiter.api.Assertions.*;

class CitadelPierTest {
    @Test void constructionLaneStaysOpenAndHasServiceBlocks() {
        for (int u=START;u<=END;u++) {
            assertNotEquals(Part.OPEN,sample(u,DECK,0));
            for (int h=1;h<=10;h++) assertEquals(Part.OPEN,sample(u,DECK+h,0));
        }
        assertEquals(Part.DOCK,sample(BERTH,DECK,0));
        assertEquals(Part.BENCH,sample(BERTH-12,DECK+1,14));
        assertEquals(Part.SMITH,sample(BERTH-12,DECK+1,17));
        for (var scale:PlanetScale.values()) {
            int x=EarthHalo.radius(scale), y=EarthHalo.deckY(scale);
            for(int side:new int[]{-1,1}) {
                assertTrue(EarthHalo.reserve(scale,x+side*BERTH,y+DECK,0));
                assertTrue(EarthHalo.reserve(scale,x,y+DECK,side*BERTH));
                assertTrue(-scale.depth(x+side*BERTH,y+DECK,0)>2000);
            }
        }
    }

    @Test void everyPhysicalPartSurvivesInterpolation() {
        for(int u=START;u<=END;u++)for(int h=DECK-18;h<=DECK+28;h++)for(int v=0;v<=HALF;v++) {
            if (sample(u,h,v)==Part.OPEN) continue;
            for (int x=u&~3;x<=u+3;x+=4) for(int y=h&~7;y<=h+7;y+=8) for(int z=v&~3;z<=v+3;z+=4)
                assertTrue(reserve(x,y,z));
        }
    }
}
