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
            for(int side:new int[]{-1,1}) {
                var north=EarthHalo.worldPos(scale,0,0,DECK,side*BERTH);
                var high=EarthHalo.worldPos(scale,0,side*BERTH,DECK,0);
                for(var port: java.util.List.of(north,high)) {
                    assertTrue(EarthHalo.reserve(scale,port.getX(),port.getY(),port.getZ()));
                    assertTrue(-scale.depth(port.getX(),port.getY(),port.getZ())>2000);
                }
            }
        }
    }

    @Test void everyPhysicalPartSurvivesInterpolation() {
        for(int u=START;u<=END;u++)for(int h=DECK-18;h<=DECK+28;h++)for(int v=0;v<=HALF;v++) {
            if (sample(u,h,v)==Part.OPEN) continue;
            for (int x=u&~7;x<=u+7;x+=8) for(int y=h&~3;y<=h+3;y+=4) for(int z=v&~7;z<=v+7;z+=8)
                assertTrue(reserve(x,y,z));
        }
    }
}
