package com.terminaldetector.drmd.world.edit;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DebrisProtectionTest {
    @Test void integratedServerDefaultRadiusDoesNotPinSpawnBuildings() {
        assertEquals(0, WorldEditSafety.effectiveRadius(false, true, 16));
    }

    @Test void dedicatedSpawnColumnsStayProtectedOnlyInOverworld() {
        assertEquals(32, WorldEditSafety.effectiveRadius(true, true, 32));
        assertEquals(0, WorldEditSafety.effectiveRadius(true, false, 32));
        assertEquals(0, WorldEditSafety.effectiveRadius(true, true, 0));
        assertEquals(0, WorldEditSafety.effectiveRadius(true, true, -1));
    }
}
