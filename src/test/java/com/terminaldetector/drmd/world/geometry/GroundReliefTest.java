package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;
import com.terminaldetector.drmd.world.geometry.HybridMesh.*;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroundReliefTest {
    private static Block natural(long mask, Relief relief) {
        return new Block(mask,true,false,true,List.of(),LogAxis.NONE,relief);
    }

    private static HybridMesh floor(int code, Relief relief, long mask, Block above) {
        var cells = new ArrayList<>(Collections.nCopies(27,natural(-1,relief)));
        cells.set(13,natural(mask,relief));
        for (int i=18; i<27; i++) cells.set(i,above);
        return new HybridMesh(new Neighbourhood(cells,code));
    }

    @Test void sampleCodesAreSharedAtEveryXYZSeamIncludingNegativeAndHugeCoordinates() {
        for (int y : new int[]{-511999,-4097,-17,0,10000,110591,523280}) {
            for (int x=-19;x<18;x++) for (int z=-17;z<=16;z++) {
                int code=GroundRelief.sites(x,y,z);
                for(int axis:new int[]{1,2,4}) {
                    int next=GroundRelief.sites(x+(axis&1), y+(axis>>2), z+(axis>>1&1));
                    for(int i=0;i<8;i++) if((i&axis)==0)
                        assertEquals(code>>>(2*(i|axis))&3, next>>>(2*i)&3);
                }
            }
        }
    }

    private static HybridMesh strip(int origin, boolean cut) {
        var cells=new ArrayList<Block>();
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) for (int x=origin-1;x<=origin+1;x++) {
            long mask=cut && x==-17 && y==0 && z==0 ? ~(1L<<MicroGrid.index(3,3,1)) : -1;
            cells.add(y>0 ? Block.AIR : natural(mask,x<-16 ? Relief.LOAM:Relief.DENSE_ROCK));
        }
        return new HybridMesh(new Neighbourhood(cells,GroundRelief.sites(origin,110591,31)));
    }

    @Test void twoOwnersOfAMixedCutKeepAllTwentyFiveSharedVerticesTogether() {
        for(boolean cut:new boolean[]{false,true}) {
            HybridMesh l=strip(-17,cut), r=strip(-16,cut);
            for(int y=0;y<=4;y++)for(int z=0;z<=4;z++){
                Point a=l.vertex(4,y,z), b=r.vertex(0,y,z);
                assertEquals(a.x(),b.x()+1,1e-12);
                assertEquals(a.y(),b.y(),1e-12);
                assertEquals(a.z(),b.z(),1e-12);
            }
        }
    }

    @Test void onlyNaturalDryInterfacesRespondToTheWorldProfile() {
        for (var relief:List.of(Relief.LOAM,Relief.ROCK,Relief.DENSE_ROCK)) {
            HybridMesh normal=floor(0,relief,-1,Block.AIR);
            HybridMesh displaced=floor(0xffff,relief,-1,Block.AIR);
            assertTrue(normal.unwarpedFullCube());
            assertFalse(displaced.unwarpedFullCube());
            assertTrue(displaced.axisAware());
            assertEquals(1-relief.depth(),displaced.vertex(2,4,2).y(),1e-12);
            assertEquals(0,HybridCellRaster.ownerAt(displaced,-1,.5,.9999,.5));
            assertEquals(HybridCellRaster.raster(displaced.collisionCells()),HybridCellRaster.raster(displaced));
            assertEquals(1,floor(0xffff,relief,-1,Block.FLUID).vertex(2,4,2).y());
            assertEquals(1,floor(0xffff,relief,-1,new Block(-1,false,true,true)).vertex(2,4,2).y());
        }
        assertEquals(1,floor(0xffff,Relief.DENSE,-1,Block.AIR).vertex(2,4,2).y());
        assertEquals(Relief.ROCK, Relief.forHardness(1.5f,true));
        assertEquals(Relief.DENSE, Relief.forHardness(1.5f,false));
        assertEquals(Relief.DENSE, Relief.forHardness(-1,true));
    }

    @Test void roundedSurfaceEmitsMatchingNormalsAndRetainsARealHole() {
        int field=3<<14;
        var solid=floor(field,Relief.LOAM,-1,Block.AIR);
        var middle=solid.vertex(2,4,2);
        assertEquals(1-.25*Relief.LOAM.depth(),middle.y(),1e-12);
        assertTrue(solid.faces().size()>1);
        var normal=solid.faces().stream().flatMap(face->face.vertices().stream())
                .filter(v -> v.position().equals(middle)).findFirst().orElseThrow().normal();
        assertTrue(normal.x()>0 && normal.y()>.95);
        assertEquals(.75*Relief.LOAM.depth(),normal.x()/normal.y(),1e-12);
        assertEquals(.75*Relief.LOAM.depth(),normal.z()/normal.y(),1e-12);
        long mask=MicroGrid.build((x,y,z)->x==0||x==3||z==0||z==3);
        var cut=floor(field,Relief.LOAM,mask,Block.AIR);
        assertEquals(solid.vertex(4,4,4),cut.vertex(4,4,4));
        assertEquals(0,HybridCellRaster.ownerAt(cut,mask,.5,.6,.5));
        assertEquals(Long.bitCount(mask),cut.collisionCells().size());
        assertEquals(HybridCellRaster.raster(cut),HybridCellRaster.raster(cut.collisionCells()));
    }

    @Test void aSingleChipDoesNotTurnAnIsolatedRoundBoulderBackIntoACube() {
        for(var relief:List.of(Relief.LOAM,Relief.ROCK,Relief.DENSE_ROCK)) {
            var cells=new ArrayList<>(Collections.nCopies(27,Block.AIR));
            cells.set(13,natural(-1L,relief));
            HybridMesh solid=new HybridMesh(new Neighbourhood(cells,0xffff));
            cells.set(13,natural(~1L,relief));
            HybridMesh cut=new HybridMesh(new Neighbourhood(cells,0xffff));
            assertEquals(63,cut.collisionCells().size());
            for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) for (int x=0;x<=4;x++) {
                if (x<2 && y<2 && z<2) continue;
                assertEquals(solid.vertex(x,y,z),cut.vertex(x,y,z));
            }
            assertNotEquals(HybridCellRaster.raster(solid),HybridCellRaster.raster(cut));
        }
    }
}
