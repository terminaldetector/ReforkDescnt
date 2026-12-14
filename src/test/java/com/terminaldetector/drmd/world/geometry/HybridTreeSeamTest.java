package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.LogAxis;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridTreeSeamTest {
    private static HybridMesh mesh(LogAxis axis, int adjacentX) {
        Block[] blocks = new Block[27];
        Arrays.fill(blocks, Block.AIR);
        Block bark = new Block(-1, true, false, true, List.of(), axis);
        blocks[13] = bark;
        if (adjacentX != 0) blocks[13 + adjacentX] = bark;
        return new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
    }

    @Test void parallelTrunksMeetOnThePhysicalPlaneWithNoIndentOnEitherSide() {
        var west = mesh(LogAxis.Y,1);
        var east = mesh(LogAxis.Y,-1);
        for (int y=0; y<=4; y++) {
            for (int z=0; z<=4; z++) {
                Point a=west.vertex(4,y,z), b=east.vertex(0,y,z);
                assertEquals(new Point(1,y*.25,.125+z*.1875),a);
                assertEquals(new Point(0,y*.25,a.z()),b);
            }
            for (int i=0; i<=2; i++) {
                assertEquals(.125,west.vertex(2+i,y,0).z());
                assertEquals(.125,east.vertex(i,y,0).z());
                assertEquals(.875,west.vertex(2+i,y,4).z());
                assertEquals(.875,east.vertex(i,y,4).z());
            }
        }
        assertNotEquals(0L,HybridCellRaster.ownerAt(west,-1,.98,.5,.15));
        assertNotEquals(0L,HybridCellRaster.ownerAt(east,-1,.02,.5,.15));
        assertEquals(0L,HybridCellRaster.ownerAt(west,-1,.98,.5,.06));
        for (var half : List.of(west,east)) {
            double x = half == west ? 1 : 0;
            var edge = half.faces().stream().filter(f -> f.direction()==2)
                    .flatMap(f -> f.vertices().stream()).filter(v -> v.position().x()==x).toList();
            assertFalse(edge.isEmpty());
            for (var v : edge) assertEquals(new Point(0,0,-1), v.normal());
        }
    }

    @Test void allBarkAxesHaveRadialNormalsAndSeparateEndGrain() {
        for (var axis : List.of(LogAxis.X,LogAxis.Y,LogAxis.Z)) {
            int cap = axis==LogAxis.X ? 4 : axis==LogAxis.Y ? 0 : 2;
            for (var face : mesh(axis,0).faces()) for (var vertex : face.vertices()) {
                var p=vertex.position();
                var n=vertex.normal();
                if ((face.direction() & ~1)==cap) {
                    assertEquals(new Point(0,0,0),n);
                } else {
                    assertEquals(1,n.x()*n.x()+n.y()*n.y()+n.z()*n.z(),1e-12);
                    assertEquals(axis==LogAxis.X ? 0 : p.x()-.5,n.x()*.375,1e-12);
                    assertEquals(axis==LogAxis.Y ? 0 : p.y()-.5,n.y()*.375,1e-12);
                    assertEquals(axis==LogAxis.Z ? 0 : p.z()-.5,n.z()*.375,1e-12);
                }
            }
        }
    }
}
