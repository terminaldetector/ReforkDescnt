package com.terminaldetector.drmd.world.contraption.mech;

import com.terminaldetector.drmd.hyrender.physics.MaskIslands;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MechPlatingTest {
    @Test void everyPanelHasOneSolidComponentAndAnExactOppositeHand() {
        for (var form:MechPlating.Form.values()) {
            assertTrue(MaskIslands.isConnected(form.left), form.name());
            assertNotEquals(MicroGrid.FULL,form.right);
            assertEquals(form.left,MicroGrid.build((x,y,z)->MicroGrid.get(form.right,3-x,y,z)),form.name());
        }
    }
}
