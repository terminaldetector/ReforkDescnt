package com.terminaldetector.drmd.world.portal.mirror;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PortalTileShapeTest {
    private static Set<BlockPos> frame(BlockPos center, Direction facing) {
        var cells = new HashSet<BlockPos>();
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            if (a == 0 && b == 0) continue;
            cells.add(switch (facing.getAxis()) {
                case X -> center.add(0, a, b);
                case Y -> center.add(a, 0, b);
                case Z -> center.add(a, b, 0);
            });
        }
        return cells;
    }

    private static Vec3 vector(BlockPos p) { return new Vec3(p.getX(), p.getY(), p.getZ()); }
    private static Vec3 normal(Direction n) { return new Vec3(n.getOffsetX(), n.getOffsetY(), n.getOffsetZ()); }

    @Test void allWallFloorAndCeilingPairsUseOneCameraTransformEvenWithAHole() {
        var a = new BlockPos(-250000, -256040, 317);
        var b = new BlockPos(254199, 146000, -712);
        for (var from : Direction.values()) for (var to : Direction.values()) {
            var source = frame(a, from);
            var target = frame(b, to);
            var pairs = PortalTileShape.match(source, from, target, to);
            var back = PortalTileShape.match(target, to, source, from);
            assertEquals(source, pairs.keySet());
            assertEquals(target, Set.copyOf(pairs.values()));
            for (var p : source) {
                var q = pairs.get(p);
                assertEquals(p, back.get(q));
                var transformed = PortalTransform.transformPoint(vector(p), vector(a), normal(from),
                        vector(b), normal(to), 1);
                assertEquals(0, transformed.minus(vector(q)).length(), 1e-8);
            }
        }
    }

    @Test void sameFacingWallsReverseLeftAndRightWithoutFlippingHeight() {
        var a = new BlockPos(0, 0, 0);
        var b = new BlockPos(10, 0, -4);
        var source = Set.of(a, a.east(), a.up());
        var target = Set.of(b, b.west(), b.up());
        var pairs = PortalTileShape.match(source, Direction.NORTH, target, Direction.NORTH);
        assertEquals(b.west(), pairs.get(a.east()));
        assertEquals(b.up(), pairs.get(a.up()));
    }

    @Test void rejectsOverlapsDifferentShapesAndClippedSelections() {
        var a = BlockPos.ORIGIN;
        var b = a.south(12);
        var shape = Set.of(a, a.east(), a.up());
        for (var wrong : java.util.List.of(shape, Set.of(b, b.east()), Set.of(b, b.east(), b.west())))
            assertTrue(PortalTileShape.match(shape, Direction.NORTH, wrong, Direction.SOUTH).isEmpty());
    }
}
