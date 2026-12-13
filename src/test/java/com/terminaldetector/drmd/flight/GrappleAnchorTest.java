package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.hyrender.core.CellAddress;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GrappleAnchorTest {
    @Test void keepsAnImmutableOwnerAtCubicAltitude() {
        var pos = new BlockPos.Mutable(-20_000_004, 523_287, 1_536_088);
        var hit = new Vec3d(-20_000_003.5, 523_287.25, 1_536_088.125);
        var grip = new GrappleAnchor(null, 3, pos, hit, Direction.DOWN);
        pos.set(0, 0, 0);
        assertEquals(new CellAddress(0, -20_000_004, 523_287, 1_536_088), grip.owner());
        assertEquals(new Vec3d(.5, .25, .125), grip.localPoint());
        assertEquals(new Vec3d(0, -1, 0), grip.normal());
        assertEquals(hit, grip.point());
    }

    @Test void retainsOnlyTheOriginalExposedContact() {
        var grip = new GrappleAnchor(null, 7, BlockPos.ORIGIN, new Vec3d(.25, .5, .5), Direction.WEST);
        assertTrue(grip.matches(VoxelShapes.cuboid(.25, 0, 0, .75, 1, 1)));
        assertTrue(grip.matches(VoxelShapes.cuboid(.25, .25, .25, .5, .75, .75)));
        assertFalse(grip.matches(VoxelShapes.empty()));
        assertFalse(grip.matches(VoxelShapes.fullCube()));
        assertFalse(grip.matches(VoxelShapes.cuboid(0, 0, 0, .25, 1, 1)));
        assertFalse(grip.matches(VoxelShapes.cuboid(.2505, 0, 0, .75, 1, 1)));
    }
}
