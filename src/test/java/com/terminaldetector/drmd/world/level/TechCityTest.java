package com.terminaldetector.drmd.world.level;

import static com.terminaldetector.drmd.world.level.TechCity.*;
import static com.terminaldetector.drmd.world.level.TechCity.Cell.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TechCityTest {
    private static Cell at(int u,int y,int v) {return cell(CENTER_X+u,DECK_Y+y,CENTER_Z+v);}

    @Test void approachesAndAContinuousSewerNetwork() {
        for (int z = -120; z <= 120; ++z) {
            for (int h=SEWER+1; h<=SEWER+3; h++) {
                if (Math.abs(z)<76 || Math.abs(z)>94) assertEquals(AIR,at(2,h,z));
                assertEquals(AIR,at(z,h,2));
            }
        }
        for (int side:new int[]{-1,1}) {
            for (int z=78;z<=94;z++) {
                int y=z-94;
                assertNotEquals(AIR,at(1,y,z*side));
                if (z>78 && z<94) assertEquals(side<0?NORTH_STEP:SOUTH_STEP,at(1,y,z*side));
                for (int head=1;head<=3;head++) assertEquals(AIR,at(1,y+head,z*side));
            }
            // Clear between the four terraces, storm drains, lift well and street.
            for (int h=SEWER+1;h<=96;h++) assertEquals(AIR,at(2,h,2));
            for (int h=SEWER+1;h<=2;h++) assertEquals(AIR,at(96*side,h,64));
            for (int z=5;z<=65;z++) for(int h=1;h<=3;h++) assertEquals(AIR,at(1,h,z*side));
        }
        assertEquals(WATER,at(0,SEWER,0));
        assertEquals(WARM,at(0,HEIGHT,0));
        assertEquals(AIR,at(0,HEIGHT+1,0));
        assertNull(at(RADIUS+1,1,0));
    }

    @Test void fortyEightWalkableTowersAndTwoOpenTestStands() {
        int count=0;
        for(int gx=-4;gx<4;gx++) for(int gz=-4;gz<4;gz++){
            int x=gx*32+16, z=gz*32+16;
            if(Math.max(Math.abs(x),Math.abs(z))<64) continue;
            int top=1;
            while (top<=HEIGHT && at(x,top,z-8)==LADDER) {
                assertEquals(METAL,at(x,top,z-9));
                top++;
            }
            assertTrue(top>=41 && top<=105,"ladder "+x+","+z+" ended at "+top);
            assertEquals(AIR,at(x,top,z-8));
            count++;
        }
        assertEquals(48,count);
        for(int sign:new int[]{-1,1}) {
            int x=16*sign;
            assertEquals(sign>0?DRIVE:MOTOR,at(x+5,49,80));
            assertEquals(sign>0?BEARING:SLIDE,at(x+5,50,80));
            assertEquals(AIR,at(x,49,80));
            assertEquals(AIR,at(x,50,80));
            for(int z=37;z<78;z++) {
                assertNotEquals(AIR,at(x,24,z),"missing skywalk at "+z);
                assertEquals(AIR,at(x+1,25,z));
                assertEquals(AIR,at(x+1,26,z));
            }
        }
    }

    @Test void positiveLatticeCoversAllEightCornersAndSamplingStaysBounded() {
        for (int x=-RADIUS;x<=RADIUS;x+=4) for (int z=-RADIUS;z<=RADIUS;z+=4)
            for(int y=-56;y<=HEIGHT;y+=8) {
                assertTrue(reserve(CENTER_X+x,DECK_Y+y,CENTER_Z+z));
                assertNotNull(at(x,y,z));
            }
        assertFalse(reserve(CENTER_X,4095,CENTER_Z));
        assertFalse(reserve(0,DECK_Y,0));
        assertFalse(candidate(128,88,-88));
        assertNull(cell(0,-255936,0));
        assertEquals(AIR,at(65,107,110));
    }
}
