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

    @Test void southStreetAndEightReturnFlightsCanBeWalkedWithoutJumping() {
        for (var scale:PlanetScale.values()) {
            var site=site(scale,scale.ordinal());
            for (int z=320;z<=470;z++) standing(site,0,0,z);
            for (int x=-7;x<=0;x++) standing(site,x,0,470);
            for (int flight=0;flight<8;flight++) {
                boolean south=(flight&1)==0;
                int x=south ? -7 : -12;
                int top=-16*flight;
                for (int k=0;k<16;k++) {
                    int z=south ? 472+k : 487-k;
                    int floor=top-k-1;
                    // The high half of each tread meets the previous step.
                    assertEquals(south ? Cell.STAIR_NORTH : Cell.STAIR_SOUTH,
                            site.cell(site.x()+x,site.y()+floor,z));
                    standing(site,x,floor,z);
                    assertEquals(Cell.AIR,site.cell(site.x()+x,site.y()+floor+3,z));
                }
                for (int z=south?488:469;z<=(south?490:471);z++)
                    for (int turn=-12;turn<=-7;turn++) standing(site,turn,top-16,z);
            }
            for (int z=280;z<=471;z++) standing(site,-12,-128,z);
            for (int x=-12;x<=6;x++) standing(site,x,-128,466);
            for (int z=466;z<=480;z++) standing(site,4,-128,z);
            for (int x=4;x<=7;x++) {
                standing(site,x,-128,479);
                standing(site,x,0,479);
            }
        }
    }

    private static void standing(Site s,int x,int floor,int z) {
        assertNotNull(s.cell(s.x()+x,s.y()+floor,z));
        assertNotEquals(Cell.AIR,s.cell(s.x()+x,s.y()+floor,z));
        for (int k=1;k<=2;k++)
            assertEquals(Cell.AIR,s.cell(s.x()+x,s.y()+floor+k,z),"headroom "+x+" "+floor+" "+z);
    }

    @Test void functionalBlocksAndLobbyAreReachableFromTheTwoDecks() {
        for (var scale:PlanetScale.values()) {
            var s=site(scale,1);
            for (var p:new Point[]{TERMINAL_A,TERMINAL_B,RELAY,LIFT_TOP,LIFT_BOTTOM}) {
                var cell=s.cell(s.x()+p.x(),s.y()+p.y(),p.z());
                assertEquals(p==RELAY ? Cell.RELAY : p==LIFT_TOP || p==LIFT_BOTTOM ? Cell.LIFT : Cell.TERMINAL,cell);
                standing(s,p.x(),p.y()-1,p.z()-1);
                int x=s.x()+p.x(),y=s.y()+p.y(),z=p.z();
                for(int a=x&~3;a<=x+3;a+=4)
                    for(int b=y&~7;b<=y+7;b+=8)
                        for(int c=z&~3;c<=z+3;c+=4) assertTrue(s.reserve(a,b,c));
            }
            for (int x=8;x<=14;x++) for (int z=477;z<=483;z++) {
                standing(s,x,-128,z);
                for (int h=-127;h<=8;h++) assertEquals(Cell.AIR,s.cell(s.x()+x,s.y()+h,z));
            }
        }
    }

    @Test void workshopRetainsBothPathsAndThreeIndependentContacts() {
        for(var scale:PlanetScale.values()) {
            var s=site(scale,1);
            for(var p:new Point[]{HiddenWorkshop.MARKET,HiddenWorkshop.DESK,HiddenWorkshop.SPARE}) {
                assertEquals(Cell.HERALD,s.cell(s.x()+p.x(),s.y()+p.y(),p.z()));
                standing(s,p.x()-1,p.y()-1,p.z()-1);
            }
            assertEquals(Cell.COVER,s.cell(s.x()+17,s.y()-127,420));
            assertEquals(Cell.WORKSHOP_CONTROL,s.cell(s.x()+58,s.y()-127,422));
            assertEquals(Cell.WORKSHOP_FEED,s.cell(s.x()+59,s.y()-127,422));
            for(int x=16;x<=56;x++) {
                if(x!=17)standing(s,x,-128,420);
                standing(s,x,-128,435);
            }
            for(int z=420;z<=435;z++)standing(s,47,-128,z);
        }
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

    @Test void crownHasAServicedLaunchPadAtTheNavigationPoint() {
        for(var scale:PlanetScale.values()) for(int seed=0;seed<2;seed++) {
            Site s=site(scale,seed);
            assertEquals(Cell.HAZARD,s.cell(s.x()+LAUNCH_PAD,s.topY(),s.z()));
            assertEquals(Cell.SERVICE,s.cell(s.x()+54,s.topY()+1,s.z()+12));
            assertEquals(Cell.WORKBENCH,s.cell(s.x()+54,s.topY()+1,s.z()+9));
            for(int h=1;h<=24;h++) assertEquals(Cell.AIR,s.cell(s.x()+LAUNCH_PAD,s.topY()+h,s.z()));
            assertTrue(s.reserve(s.x()+60,s.topY()+8,s.z()+12));
        }
    }
}
