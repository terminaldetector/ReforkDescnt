package com.terminaldetector.drmd.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AirMineTickTest {
    @Test void usesUnpackedSignedCoordinatesAcrossTheEntireCubicWorld() {
        var cell=AirMineTick.Cell.at(-.001,523287.9,-3.99);
        assertEquals(cell,AirMineTick.Cell.at(-4,523284,-4));
        assertNotEquals(cell,AirMineTick.Cell.at(0,523287,-4));
        assertNotEquals(cell,AirMineTick.Cell.at(-4,523287-4096,-4));
        assertTrue(cell.bounds().contains(1.999,523287.9,-3.99));
    }

    @Test void stackedEntitiesShareOneVisualPulseEveryTwentyFourTicks() {
        var cell=AirMineTick.Cell.at(-5,-200,4098);
        int count=0;
        for (long tick=0;tick<240;tick++) if(cell.blipTick(tick)) count++;
        assertEquals(10,count);
    }
}
