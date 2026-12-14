package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridTrimTest {
    private static HybridMesh beside(long mask) {
        var cells=new ArrayList<>(Collections.nCopies(27,Block.AIR));
        cells.set(13,new Block(-1,true,false,true));
        cells.set(14,new Block(mask,false,true,true,List.of(),HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE,true));
        return new HybridMesh(new HybridMesh.Neighbourhood(cells));
    }

    @Test void upperAndLowerSlabsPinOnlyTheirActualHalfOfTheBank() {
        for(boolean upper : new boolean[]{false,true}) {
            var mesh=beside(MicroGrid.build((x,y,z)->(y>=2)==upper));
            int free=upper?0:4;
            for(int y=0;y<=4;y++) for(int z=0;z<=4;z++) {
                Point p=mesh.vertex(4,y,z);
                if(upper ? y>=2 : y<=2) assertEquals(new Point(1,y*.25,z*.25),p);
                else assertTrue(p.x()<1);
            }
            var side=mesh.faces().stream().filter(f->f.direction()==5).toList();
            assertFalse(side.isEmpty());
            for(var face:side) for(var vertex:face.vertices())
                assertTrue(upper ? vertex.texturePosition().y()<=.5 : vertex.texturePosition().y()>=.5);
            assertEquals(0L,HybridCellRaster.ownerAt(mesh,-1,.96,free==0?.09:.91,.5));
            assertNotEquals(0L,HybridCellRaster.ownerAt(mesh,-1,.96,free==0?.91:.09,.5));
        }
    }

    @Test void stairRiserStaysSquareAndTheExposedShoulderCanRoundOff() {
        var mesh=beside(MicroGrid.build((x,y,z)->y<2 || z>=2));
        for(int y=0;y<=4;y++) for(int z=0;z<=4;z++)
            if(y<=2 || z>=2) assertEquals(new Point(1,y*.25,z*.25),mesh.vertex(4,y,z));
        assertEquals(new Point(.75,.75,.25),mesh.vertex(4,4,0));
        assertTrue(mesh.faces().stream().anyMatch(f->f.direction()==5));
    }
}
