package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HorizonCoastTest {
    @Test void addedBandsAreAlignedAndLeaveRoomForFarCoverage() {
        for (double drop : new double[]{70,330,510,812,996,10000}) {
            var base=HorizonGrid.plan(0,HorizonProjection.MAX_TRUE_RADIUS,drop);
            var grid=HorizonGrid.coast(base);
            assertArrayEquals(new int[]{2,4,8,16},java.util.Arrays.copyOf(grid.cells(),4));
            assertEquals(base.outer(),grid.outer());
            for(int x=-17;x<16;x++) {
                HorizonGrid.Bounds inner=null;
                long total=0;
                for(int i=0;i<grid.rings();i++) {
                    int pitch=grid.cells()[i];
                    var box=grid.bounds(i,x+.25,-.75,64);
                    assertEquals(0,box.minX()%pitch);
                    total+=box.cellsAtPitch(pitch);
                    if(inner!=null) {
                        assertEquals(0,inner.maxX()%pitch);
                        assertTrue(box.minX()<=inner.minX() && box.maxZ()>=inner.maxZ());
                        total-=inner.cellsAtPitch(pitch);
                    }
                    inner=box;
                }
                assertTrue(total<155904,"base quads "+total);
            }
        }
    }

    @Test void signedQuadrantsNeverRepeatAndUpdatesReachTheFinestBand() {
        var tile=new SurfaceSection();
        tile.set(31,0,85,0x283048,0,0x0300_0200_0100_0000L);
        var reader=new MeshSurfaceReader(key -> key==SectionKey.of(0,-1,0)?tile:null,null,null);
        for(int z=0;z<16;z++) for(int x=-16;x<0;x++)
            assertEquals(85-((x+16)>>3)-2*(z>>3),reader.fineHeight(x,z));
        var box=new HorizonGrid.Bounds(-72,-72,72,72);
        var near=new HorizonPatch(box,null,2,4,0,10,0,100,new HorizonPageBounds[0]);
        assertTrue(near.affected(SectionKey.of(0,-1,0)));
    }
}
