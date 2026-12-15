package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.world.portal.mirror.MirrorEdges;
import com.terminaldetector.drmd.world.portal.mirror.MirrorPanelGeometry;
import com.terminaldetector.drmd.world.portal.mirror.MirrorReflection;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class MirrorPanelTest {
    private static MirrorScanner.MirrorFace panel(BlockPos pos, Direction facing) {
        var normal = MirrorReflection.normalFor(facing);
        return new MirrorScanner.MirrorFace(pos, facing, MirrorPanelGeometry.front(pos, normal), normal, null);
    }

    @Test void reflectivePlaneMatchesTheExposedCollisionFaceOnEveryMount() {
        var pos = new BlockPos(-17, 10064, 15);
        for (var facing : Direction.values()) {
            var pane = panel(pos, facing);
            var wall = Vec3d.ofCenter(pos).subtract(pane.normal().multiply(.5));
            var front = wall.add(pane.normal().multiply(.125));
            assertEquals(front, pane.planePoint());
            var shape = MirrorPanelGeometry.shape(facing);
            var hit = shape.raycast(wall.add(pane.normal()), wall, pos);
            assertNotNull(hit);
            assertEquals(facing, hit.getSide());
            assertEquals(0, front.squaredDistanceTo(hit.getPos()), 1e-12);
            assertEquals(wall.add(pane.normal().multiply(.0625)), shape.getBoundingBox().offset(pos).getCenter());
        }
    }

    @Test void aJoinedSheetUsesTheInsetPlaneAndLeavesRemovedPanelsOpen() {
        for (var facing : Direction.values()) {
            var origin = new BlockPos(15, 15, 15);
            var axes = MirrorEdges.directions(facing);
            var sheet = new ArrayList<MirrorScanner.MirrorFace>();
            for (int i = 0; i < 3; i++) {
                sheet.add(panel(origin.offset(axes[1], i), facing));
                sheet.add(panel(origin.offset(axes[1], i).offset(axes[3]), facing));
            }
            var groups = MirrorSurface.join(sheet);
            assertEquals(1, groups.size());
            var surface = groups.getFirst();
            assertTrue(surface.faces(Vec3d.ofCenter(origin)));
            assertFalse(surface.faces(Vec3d.ofCenter(origin.offset(facing.getOpposite()))));
            var quads = MirrorSurface.cubeApertures(surface.panes());
            assertEquals(1, quads.size());
            var q = quads.getFirst();
            assertEquals(6, q[1].minus(q[0]).cross(q[3].minus(q[0])).length(), 1e-9);
            var anchor = surface.anchor();
            for (var p : q) {
                var delta = new Vec3d(p.x(), p.y(), p.z()).subtract(anchor.planePoint());
                assertEquals(.002, delta.dotProduct(anchor.normal()), 1e-9);
            }

            sheet.remove(3);
            var open = MirrorSurface.cubeApertures(MirrorSurface.join(sheet).getFirst().panes());
            double area = 0;
            for (var rect : open) area += rect[1].minus(rect[0]).cross(rect[3].minus(rect[0])).length();
            assertEquals(5, area, 1e-9);
            sheet.remove(2);
            assertEquals(2, MirrorSurface.join(sheet).size());
        }
    }
}
