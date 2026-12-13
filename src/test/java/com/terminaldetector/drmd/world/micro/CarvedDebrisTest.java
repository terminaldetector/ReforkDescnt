package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CarvedDebrisTest {
    @Test void onlyFreshPartialSubtractionProducesChips() {
        var full = new CellSnapshot(-1, 0, 0);
        var first = full.replace(~0x12L);
        var second = first.replace(~0x53L);
        assertEquals(0x12L, CarvedDebris.removed(full, first));
        assertEquals(0x41L, CarvedDebris.removed(first, second));
        assertEquals(0L, CarvedDebris.removed(second, second));
        assertEquals(0L, CarvedDebris.removed(first, first.touch()));
        assertEquals(0L, CarvedDebris.removed(first, new CellSnapshot(1, 0, 0)));
        assertEquals(0L, CarvedDebris.removed(first, first.replace(-1)));
        assertEquals(0L, CarvedDebris.removed(first, first.replace(0)));
    }
}
