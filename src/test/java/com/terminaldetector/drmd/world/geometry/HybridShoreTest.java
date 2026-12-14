package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridShoreTest {
    private static final Block ROCK=new Block(-1,true,false,true);
    private static final Block SAND=new Block(-1,true,false,true,List.of(),
            HybridMesh.LogAxis.NONE,HybridMaterialPolicy.Relief.SOFT);

    private static HybridMesh bank(int origin,boolean water) {
        var blocks=new ArrayList<Block>();
        for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++) {
            int worldX=x+origin;
            if (y==0 && z==0) blocks.add(worldX < -16 ? SAND : ROCK);
            else if (water && worldX < -16 && y==0 && z==-1) blocks.add(Block.FLUID);
            else blocks.add(Block.AIR);
        }
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks));
    }

    @Test void aFluidEdgeAtASectionCornerClosesOnlyTheWetSideOfTheBank() {
        var wet=bank(-17,true);
        var next=bank(-16,true);
        var dry=bank(-17,false);
        for(int y=0;y<=4;y++) {
            Point p=wet.vertex(4,y,0), q=next.vertex(0,y,0);
            assertEquals(0,p.z(),1e-12);
            assertEquals(p.x(),1+q.x(),1e-12);
            assertEquals(p.y(),q.y(),1e-12);
            assertEquals(p.z(),q.z(),1e-12);
            assertEquals(dry.vertex(4,y,0).y(),p.y(),1e-12);
            assertTrue(next.vertex(4,y,0).z()>0,"dry edge still curves");
            assertEquals(dry.vertex(4,y,4),wet.vertex(4,y,4));
        }
        assertTrue(wet.vertex(4,4,0).y()<1,"shore keeps its sloped crest");
        assertNotEquals(0L,HybridCellRaster.ownerAt(wet,-1,.87,.5,.03));
        assertEquals(0L,HybridCellRaster.ownerAt(dry,-1,.87,.5,.03));
        var shore=wet.faces().stream().filter(f -> f.direction()==2).toList();
        assertFalse(shore.isEmpty());
        for(var f:shore) for(var v:f.vertices()) assertEquals(0,v.position().z(),1e-12);
    }

    @Test void aFlatSeabedRetainsOneQuadAndOneSolidVolume() {
        var blocks=new ArrayList<Block>();
        for (int i=0;i<27;i++) blocks.add(i>=18 ? Block.FLUID : SAND);
        var mesh=new HybridMesh(new HybridMesh.Neighbourhood(blocks));
        assertTrue(mesh.unwarpedFullCube());
        assertFalse(mesh.axisAware());
        assertEquals(1,mesh.faces().size());
        assertEquals(1,mesh.faces().getFirst().direction());
    }

    @Test void liquidContactIsSymmetricInAllDirectionsAndOwnsNoTerrainCells() {
        assertNotEquals(Block.AIR,Block.FLUID);
        assertFalse(Block.FLUID.occludes());
        assertEquals(0L,Block.FLUID.mask());
        for (int stride : new int[]{1,9,3}) for (int sign : new int[]{-1,1}) {
            var blocks=new ArrayList<>(Collections.nCopies(27,Block.AIR));
            blocks.set(13,ROCK);
            blocks.set(13+stride*sign,Block.FLUID);
            var mesh=new HybridMesh(new HybridMesh.Neighbourhood(blocks));
            int i=sign<0 ? 0 : 4;
            var p=stride==1?mesh.vertex(i,0,0):stride==9?mesh.vertex(0,i,0):mesh.vertex(0,0,i);
            assertEquals(new Point(stride==1?i*.25:.25,stride==9?i*.25:.25,stride==3?i*.25:.25),p);
        }
    }
}
