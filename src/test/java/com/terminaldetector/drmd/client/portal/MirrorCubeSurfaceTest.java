package com.terminaldetector.drmd.client.portal;

import java.util.*;
import net.minecraft.util.math.*;
import com.terminaldetector.drmd.world.portal.mirror.MirrorEdges;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MirrorCubeSurfaceTest {
    private static MirrorScanner.MirrorFace face(BlockPos pos,Direction direction) {
        var n=Vec3d.of(direction.getVector());
        return new MirrorScanner.MirrorFace(pos,direction,Vec3d.ofCenter(pos).add(n.multiply(.5)),n,null);
    }

    @Test void aSingleCubeKeepsAllSixIndependentPlanes() {
        var faces=new ArrayList<MirrorScanner.MirrorFace>();
        for (var d:Direction.values()) faces.add(face(BlockPos.ORIGIN,d));
        var groups=MirrorSurface.join(faces);
        assertEquals(6,groups.size());
        assertEquals(3,groups.stream().filter(g->g.faces(new Vec3d(2,2,2))).count());
        for (var group:groups) {
            var center=Vec3d.ofCenter(BlockPos.ORIGIN);
            assertFalse(group.faces(center));
            assertTrue(group.faces(center.add(group.anchor().normal())));
        }
    }

    @Test void eachWallIsOneFullQuadUntilCut() {
        for (var facing:Direction.values()) {
            var axes=MirrorEdges.directions(facing);
            var wall=new ArrayList<MirrorScanner.MirrorFace>();
            var origin=new BlockPos(14,14,14);
            for (int i=0;i<5;i++) for(int j=0;j<5;j++)
                wall.add(face(origin.offset(axes[1],i).offset(axes[3],j),facing));
            var full=MirrorSurface.cubeApertures(MirrorSurface.join(wall).getFirst().panes());
            assertEquals(1,full.size());
            assertEquals(25,area(full),1e-8);
            var hole=wall.remove(12).planePoint();
            var opened=MirrorSurface.cubeApertures(MirrorSurface.join(wall).getFirst().panes());
            assertEquals(24,area(opened),1e-8);
            for (var rect:opened) {
                var mid=rect[0].plus(rect[2]).scaled(.5);
                assertTrue(Math.abs(mid.x()-hole.x)>Math.abs(rect[2].x()-rect[0].x())/2+.01 ||
                           Math.abs(mid.y()-hole.y)>Math.abs(rect[2].y()-rect[0].y())/2+.01 ||
                           Math.abs(mid.z()-hole.z)>Math.abs(rect[2].z()-rect[0].z())/2+.01);
            }
        }
    }

    private static double area(List<PortalTransform.Vec3[]> quads) {
        double area=0;
        for (var q:quads) area+=q[1].minus(q[0]).cross(q[3].minus(q[0])).length();
        return area;
    }
}
