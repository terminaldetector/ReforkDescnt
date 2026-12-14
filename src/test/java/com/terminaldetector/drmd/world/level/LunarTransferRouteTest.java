package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.level.BabelComplex.Cell;
import static com.terminaldetector.drmd.world.level.LunarTransferRoute.*;
import static org.junit.jupiter.api.Assertions.*;

class LunarTransferRouteTest {
    @Test void radialCheckpointsAndOpenFreightBoreOnEveryScale() {
        for (var scale : PlanetScale.values()) {
            var route = of(scale);
            for (int i=0; i<STATIONS; i++) {
                int deck = route.deck(i);
                if (i<2) {
                    double elevation = -scale.depth(PILOT_X,deck,Z);
                    assertEquals(i==0 ? 5000 : 8000,elevation,1);
                }
                var bench = route.repairDeck(i);
                int x = bench.getX(), y = bench.getY();
                assertEquals(Cell.WORKBENCH,route.cell(x,y,Z-4));
                assertEquals(Cell.SERVICE,route.cell(x,y,Z+4));
                assertEquals(Cell.POWER,route.cell(PILOT_X+64,deck+4,Z));
                assertEquals(Cell.INDICATOR,route.cell(PILOT_X+63,deck+4,Z));
                for (int u=PILOT_X; u<=x; u++) {
                    assertEquals(Cell.AIR,route.cell(u,y,Z));
                    assertEquals(Cell.AIR,route.cell(u,y+1,Z));
                    assertEquals(Cell.AIR,route.cell(u,y+2,Z));
                }
                for (int h=-32; h<=32; h++) {
                    assertFalse(route.reserve(PILOT_X,deck+h,Z));
                    assertEquals(Cell.AIR,route.cell(PILOT_X+15,deck+h,Z+15));
                    assertEquals(Cell.AIR,route.cell(CARGO_X+63,deck+h,Z+63));
                }
                assertEquals(i<3 ? Cell.LIGHT : Cell.AIR,route.cell(CARGO_X+72,deck,Z));
                // Native interpolation must reserve every corner around equipment.
                for (int u : new int[]{x, x+4}) for (int v : new int[]{-4,0,4,8})
                    for (int h : new int[]{y&~7,(y&~7)+8}) assertTrue(route.reserve(u,h,v));
            }
        }
    }

    @Test void farSideMeetsTheOriginalShaftWithoutMovingTheReactorOrLegacyWorld() {
        for (var scale:PlanetScale.values()) {
            int centre=scale.moonCenterY();
            for (int y=centre; y<scale.moonTopY(); y+=4) {
                assertTrue(ArchonMoon.polarWall(PILOT_X+8,y,Z,centre)<=-8);
            }
            assertTrue(ArchonMoon.routeWall(PILOT_X,centre+128,Z,centre)>0);
            assertFalse(of(scale).inRange(centre,true));
            assertTrue(of(scale).inRange(centre,false));
            assertFalse(of(scale).inRange(scale.moonTopY()+128,false));
        }
    }
}
