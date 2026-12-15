package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.LogAxis;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridCanopyTest {
    private static final Block LEAF = new Block(-1,true,false,false,List.of(),LogAxis.NONE,
            HybridMaterialPolicy.Relief.CANOPY);

    private static HybridMesh mesh(Block self, int side, Block neighbour) {
        Block[] blocks = new Block[27];
        Arrays.fill(blocks,Block.AIR);
        blocks[13]=self;
        blocks[13+side]=neighbour;
        return new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
    }

    @Test void exposedLeafClusterIsSphericalInRenderAndOccupiesItsOuterShell() {
        var crown = mesh(LEAF,1,Block.AIR);
        assertTrue(crown.axisAware(),"moving tree uses intermediate lattice bounds");
        double radius = (.5-.25*HybridMaterialPolicy.Relief.CANOPY.smoothing())*Math.sqrt(3);
        var faces = crown.faces();
        assertTrue(faces.size()>6);
        for (var face : faces) for (var vertex : face.vertices()) {
            var p=vertex.position();
            double x=p.x()-.5,y=p.y()-.5,z=p.z()-.5;
            assertEquals(radius*radius,x*x+y*y+z*z,1e-12);
            assertEquals(x/radius,vertex.normal().x(),1e-12);
            assertEquals(y/radius,vertex.normal().y(),1e-12);
            assertEquals(z/radius,vertex.normal().z(),1e-12);
        }
        assertNotEquals(0L,HybridCellRaster.ownerAt(crown,-1,.5,.82,.5));
        assertEquals(0L,HybridCellRaster.ownerAt(crown,-1,.82,.82,.82));
        var soil = mesh(new Block(-1,true,false,false,List.of(),LogAxis.NONE,
                HybridMaterialPolicy.Relief.SOFT),1,Block.AIR);
        assertEquals(crown.collisionCells(),soil.collisionCells());
        assertNotEquals(0L,HybridCellRaster.ownerAt(soil,-1,.5,.82,.5));
        assertEquals(0L,HybridCellRaster.ownerAt(soil,-1,.82,.82,.82));
    }

    @Test void canopyBulgeFadesExactlyAtOtherOwnersIncludingBarkAndCarvedLeaves() {
        for (var other : List.of(LEAF, new Block(-1,true,false,true,List.of(),LogAxis.Y),
                new Block(-1,false,true,true), new Block(~1L,true,false,false))) {
            var left=mesh(LEAF,1,other);
            var right=mesh(other,-1,LEAF);
            assertTrue(left.vertex(0,2,2).x()<left.vertex(0,0,0).x());
            for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) {
                Point a=left.vertex(4,y,z), b=right.vertex(0,y,z);
                assertEquals(a.x(),1+b.x(),1e-12);
                assertEquals(a.y(),b.y(),1e-12);
                assertEquals(a.z(),b.z(),1e-12);
                if (other.anchor()) assertEquals(new Point(1,y*.25,z*.25),a);
            }
        }
    }
}
