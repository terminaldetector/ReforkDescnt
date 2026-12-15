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

    @Test void roundedHousingsHaveContinuousMaterialAcrossCellBoundaries() {
        for (var shape : MechPlating.Drum.values()) {
            int depth = shape == MechPlating.Drum.KNEE ? 1 : 2;
            for (int x=-1; x<=1; x++) for (int y=-1; y<=1; y++) for (int z=-depth; z<=depth; z++) {
                long cell = shape.mask(x,y,z);
                assertTrue(MaskIslands.isConnected(cell), shape.name());
                // Each piece must be bonded to the next section towards the axle.
                if (x==0 && y==0 && z==0) continue;
                int dx = -Integer.signum(x), dy = dx==0 ? -Integer.signum(y) : 0;
                int dz = dx==0 && dy==0 ? -Integer.signum(z) : 0;
                long inward = shape.mask(x+dx,y+dy,z+dz);
                long contact = MicroGrid.build((u,v,w) -> MicroGrid.get(cell,u,v,w)
                        && MicroGrid.get(inward,u-3*dx,v-3*dy,w-3*dz));
                assertTrue(Long.bitCount(contact)>=4, shape + " " + x + "," + y + "," + z);
            }
        }
    }
}
