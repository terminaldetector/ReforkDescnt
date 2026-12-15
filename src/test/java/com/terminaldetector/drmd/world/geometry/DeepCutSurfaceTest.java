package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DeepCutSurfaceTest {
    private static Block earth(long mask, Relief material) {
        return new Block(mask,true,false,true,List.of(),HybridMesh.LogAxis.NONE,material);
    }

    private static HybridMesh inside(Block source) {
        var halo=new ArrayList<>(Collections.nCopies(27,earth(-1,Relief.ROCK)));
        halo.set(13,source);
        return new HybridMesh(new HybridMesh.Neighbourhood(halo,0xffff));
    }

    @Test void deepStairMovesTowardTheSlopeWithoutChangingTheMask() {
        long stair=MicroGrid.build((x,y,z)->y<=x);
        double previous=0;
        for (var material:List.of(Relief.DENSE_ROCK, Relief.ROCK, Relief.LOAM)) {
            var mesh=inside(earth(stair,material));
            Point p=mesh.vertex(2,2,2);
            // The ideal diagonal of this cut is y=x+1/8. Both components
            // of the displacement soften the original right angle.
            assertEquals(.5,p.z(),1e-12);
            assertEquals(1,p.x()+p.y(),1e-12);
            assertTrue(p.y()-p.x()>previous);
            assertTrue(p.y()-p.x()>.07 && p.y()-p.x()<.13);
            previous=p.y()-p.x();
            assertEquals(stair,mesh.occupancy());
            assertEquals(HybridCellRaster.raster(mesh),HybridCellRaster.raster(mesh.collisionCells()));
            var hit=new HybridCellRaster.Surface(mesh).trace(p.x(),p.y()+.08,p.z(),0,-.16,0);
            assertNotNull(hit);
            assertEquals(.5,hit.fraction(),1e-8);
            assertNotEquals(0,hit.owner()&stair);
        }
        var rigid=inside(new Block(stair,false,true,true,List.of(),HybridMesh.LogAxis.NONE,Relief.DENSE,true));
        assertEquals(new Point(.5,.5,.5),rigid.vertex(2,2,2));
    }

    private static HybridMesh corner(int owner) {
        var halo=new ArrayList<Block>();
        int ix=(owner&1)-1, iy=(owner>>2)-1, iz=(owner>>1&1)-1;
        for(int y=iy-1;y<=iy+1;y++) for(int z=iz-1;z<=iz+1;z++) for(int x=ix-1;x<=ix+1;x++) {
            long mask=(x|y|z)==0 ? MicroGrid.build((a,b,c)->a>=2 || b>=2 || c>=2) : -1;
            halo.add(earth(mask,y<0? Relief.LOAM : x<0? Relief.ROCK : Relief.DENSE_ROCK));
        }
        return new HybridMesh(new HybridMesh.Neighbourhood(halo,GroundRelief.sites(ix-16,iy+523168,iz-16)));
    }

    @Test void eightOwnersOfACutAgreeOnAllTwelveFacesIncludingTheCorner() {
        HybridMesh[] meshes=new HybridMesh[8];
        for(int i=0;i<8;i++) meshes[i]=corner(i);
        Point shared=meshes[7].vertex(0,0,0);
        assertTrue(shared.x()>0 && shared.y()>0 && shared.z()>0);
        for (int i=0;i<8;i++) for (int axis:new int[]{1,2,4}) {
            if ((i&axis)!=0) continue;
            for(int a=0;a<=4;a++) for(int b=0;b<=4;b++) {
                int x=axis==1?0:a, y=axis==4?0:b, z=axis==2?0:axis==1?a:b;
                int dx=axis&1, dy=axis>>2, dz=axis>>1&1;
                Point p=meshes[i].vertex(x+4*dx,y+4*dy,z+4*dz);
                Point q=meshes[i|axis].vertex(x,y,z);
                assertEquals(q.x()+dx,p.x(),1e-12);
                assertEquals(q.y()+dy,p.y(),1e-12);
                assertEquals(q.z()+dz,p.z(),1e-12);
            }
        }
    }

    @Test void aSingleQuarterTunnelStaysOpenInTheRayAndTheMovingCollider() {
        long mask=MicroGrid.build((x,y,z)->y!=1 || z!=1);
        var tunnel=new HybridMesh(new HybridMesh.Neighbourhood(Collections.nCopies(27,earth(mask,Relief.LOAM))));
        var shell=new HybridCellRaster.Surface(tunnel);
        assertNull(shell.trace(-.5,.375,.375,2,0,0));
        assertNotNull(shell.trace(.5,.375,.375,0,.5,0));
        for (int x=0;x<16;x++)
            assertEquals(0,HybridCellRaster.ownerAt(tunnel,mask,(x+.5)/16,.375,.375));
    }
}
