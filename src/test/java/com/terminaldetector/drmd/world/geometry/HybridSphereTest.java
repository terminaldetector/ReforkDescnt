package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.*;
import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class HybridSphereTest {
    private static HybridMesh patch(int x,int y,int z,boolean hole,Relief relief) {
        Block rock=new Block(-1,true,false,true,List.of(),LogAxis.NONE,relief);
        var halo=new ArrayList<Block>(27);
        for (int j=y-1;j<=y+1;j++) for(int k=z-1;k<=z+1;k++) for(int i=x-1;i<=x+1;i++)
            halo.add(((i|j|k)==0) != hole ? rock : Block.AIR);
        return new HybridMesh(new Neighbourhood(halo));
    }

    @Test void allOuterSitesHaveSharedRadiusAndRadialNormals() {
        for (Relief relief:Relief.values()) {
            HybridMesh rock=patch(0,0,0,false,relief);
            double radius=Math.min(.5,Math.sqrt(3)*(.5-.25*relief.smoothing()));
            assertEquals(96,rock.faces().size());
            for (Face face:rock.faces()) for (Vertex vertex:face.vertices()) {
                Point p=vertex.position();
                double x=p.x()-.5,y=p.y()-.5,z=p.z()-.5;
                assertEquals(radius*radius,x*x+y*y+z*z,1e-12);
                assertEquals(1,(x*vertex.normal().x()+y*vertex.normal().y()+z*vertex.normal().z())/radius,1e-12);
            }
            assertEquals(HybridCellRaster.raster(rock.collisionCells()),HybridCellRaster.raster(rock));
        }
    }

    @Test void allSixOwnersWrapTheSameSphericalPocketIncludingNormalsAndPicks() {
        for(int[] dir:new int[][]{{1,0,0},{0,-1,0},{0,0,1},{-1,0,0},{0,0,-1},{0,1,0}}) {
            HybridMesh pocket=patch(dir[0],dir[1],dir[2],true,Relief.DENSE);
            var faces=pocket.faces();
            assertEquals(16,faces.size());
            for(var face:faces) for(var v:face.vertices()) {
                double x=dir[0]+v.position().x()-.5, y=dir[1]+v.position().y()-.5, z=dir[2]+v.position().z()-.5;
                double radius=Math.sqrt(3)/4;
                assertEquals(radius*radius,x*x+y*y+z*z,1e-12);
                assertEquals(-radius,x*v.normal().x()+y*v.normal().y()+z*v.normal().z(),1e-12);
            }
            assertEquals(0,HybridCellRaster.ownerAt(pocket,-1,.5-dir[0]*.65,.5-dir[1]*.65,.5-dir[2]*.65));
            assertNotEquals(0,HybridCellRaster.ownerAt(pocket,-1,.5-dir[0]*.50,.5-dir[1]*.50,.5-dir[2]*.50));
        }
    }
}
