package com.terminaldetector.drmd.world.reactor;

import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.reactor.ReactorCycle.*;
import static org.junit.jupiter.api.Assertions.*;

class ReactorCycleTest {
    private static final Layout BARE=new Layout(0,0,0);
    private static final Layout SHIP_GRID=new Layout(4,1,0);
    private static final Layout STATION_GRID=new Layout(4,2,4);

    @Test void allThreeAxesAndBothShipPolaritiesAreEquivalent() {
        for (int axis : new int[]{3,12,48}) {
            int ring=63 ^ axis;
            assertEquals(SHIP_GRID,Layout.measure(ring,Integer.highestOneBit(axis),0));
            assertEquals(SHIP_GRID,Layout.measure(ring,Integer.lowestOneBit(axis),0));
            assertEquals(STATION_GRID,Layout.measure(ring,axis,ring));
        }
    }

    @Test void correctCountsWithMisalignedSocketsCannotUpgrade() {
        assertEquals(COMPACT,Layout.measure(0b111010,0b000101,0b111010).capacity());
        assertEquals(SHIP,Layout.measure(0b111100,0b000011,0b111010).capacity());
        assertEquals(COMPACT,Layout.measure(0b111111,0,0b111111).capacity());
    }

    @Test void compactPowerSurvivesPartialConstruction() {
        var core=stable(COMPACT);
        assertEquals(core,core.advance(new Layout(3,2,3)));
        assertEquals(4,core.signal());
        var ship=core.advance(SHIP_GRID);
        assertEquals(10,ship.signal());
        assertEquals(15,ship.advance(STATION_GRID).signal());
    }

    @Test void aStationNeedsAllItsOriginalPartsToCancelTheCountdown() {
        var alarm=stable(STATION).advance(new Layout(4,2,3));
        assertEquals(CRITICAL,alarm.stage());
        assertEquals(0,alarm.signal());
        assertEquals(20,alarm.seconds());
        assertEquals(alarm,alarm.advance(null));
        for (int i=0;i<3;i++) alarm=alarm.advance(SHIP_GRID);
        assertEquals(5,alarm.seconds());
        assertEquals(stable(STATION),alarm.advance(STATION_GRID));
        var spent=alarm.advance(SHIP_GRID);
        assertEquals(stable(SPENT),spent);
        assertEquals(0,spent.signal());
        assertEquals(spent,spent.advance(STATION_GRID));
    }

    @Test void shipRepairAndUpgradeBothCancelDamage() {
        var alarm=stable(SHIP).advance(BARE);
        assertEquals(CRITICAL,alarm.stage());
        assertEquals(stable(SHIP),alarm.advance(SHIP_GRID));
        assertEquals(stable(STATION),alarm.advance(STATION_GRID));
    }
}
