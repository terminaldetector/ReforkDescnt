package com.terminaldetector.drmd.world.build;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrbitalConstructionFootprintTest {
    @Test
    void rodIsContiguousInAllSixDirectionsAtOrbitalAltitude() {
        var eyeCell = new BlockPos(-640, 6521, 352);
        for (var tier : ConstructLaserTier.values()) {
            for (var face : Direction.values()) {
                var cells = OrbitalConstruction.positions(eyeCell.toCenterPos(), Vec3d.of(face.getVector()), tier);
                assertEquals(eyeCell.offset(face, 6), cells.getFirst());
                assertEquals(eyeCell.offset(face, 5 + OrbitalConstruction.length(tier)), cells.getLast());
                assertTrue(OrbitalConstruction.isFootprint(cells, tier));
                var changed = new ArrayList<>(cells);
                changed.set(1, changed.getFirst());
                assertFalse(OrbitalConstruction.isFootprint(changed, tier));
            }
        }
    }

    @Test
    void existingTierShapeIndicesRemainStable() {
        assertEquals(ConstructShape.LINE, ConstructShapes.shapeAt(ConstructLaserTier.GREEN, 0));
        assertEquals(ConstructShape.BOX_FRAME, ConstructShapes.shapeAt(ConstructLaserTier.YELLOW, 2));
        assertEquals(ConstructShape.STREAM, ConstructShapes.shapeAt(ConstructLaserTier.BLUE, 5));
        assertEquals(ConstructShape.TORUS, ConstructShapes.shapeAt(ConstructLaserTier.PURPLE, 9));
        assertEquals(ConstructShape.ORBITAL_ROD, ConstructShapes.shapeAt(ConstructLaserTier.PURPLE, 10));
    }
}
