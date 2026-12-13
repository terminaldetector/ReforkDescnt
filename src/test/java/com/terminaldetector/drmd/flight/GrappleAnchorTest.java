package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.hyrender.core.CellAddress;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess.BodyHit;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import org.junit.jupiter.api.Test;

import java.util.UUID;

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

    @Test void turnedGridRetainsOnlyTheSameExposedLocalContactOnNewerShape() {
        var block = new BlockPos(-7, 2, 5);
        var mount = new GrappleAnchor.Mount(new UUID(1,2), 2, 80,
                new Vec3d(-20_000_003.5, 523_287.25, 1_536_088.125), new Vec3d(0, 0, 1));
        var cut = new CellSnapshot(-2L, 4, 4);
        var grip = new GrappleAnchor(null, 7, block, new Vec3d(.25, .5, .5),
                Direction.WEST, null, -3, cut, mount);
        assertEquals(80, grip.revision());
        assertEquals(mount.point(), grip.point());
        assertEquals(mount.normal(), grip.normal());
        var p = new Vec3(-6.75, 2.5, 5.5);
        var n = new Vec3(-1, 0, 0);
        var updated = new CellSnapshot(-4L, 5, 5);
        var contact = hit(block, p, n, 81, false);
        assertTrue(grip.matches(contact, updated));
        assertFalse(grip.matches(hit(block, p, n, 79, false), updated));
        assertFalse(grip.matches(hit(block, p, n, 81, true), updated));
        assertFalse(grip.matches(hit(block, p, n.scaled(-1), 81, false), updated));
        assertFalse(grip.matches(hit(block, p.plus(n.scaled(.25)), n, 81, false), updated));
        assertFalse(grip.matches(hit(block.west(), p, n, 81, false), updated));
        assertFalse(grip.matches(contact, null));
        assertFalse(grip.matches(contact, new CellSnapshot(-4L, 3, 3)));
        assertFalse(grip.matches(contact, new CellSnapshot(-1L, 5, 5)));
        assertFalse(grip.matches(null, updated));
    }

    private static BodyHit hit(BlockPos pos, Vec3 point, Vec3 normal, long revision, boolean inside) {
        return new BodyHit(pos, point, normal, new Vec3(8, 6, 4), new Vec3(0, 0, 1), .5, revision, inside);
    }
}
