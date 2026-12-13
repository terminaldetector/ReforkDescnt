package com.terminaldetector.drmd.client.hud;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static com.terminaldetector.drmd.client.hud.WireMapSurvey.*;
import static org.junit.jupiter.api.Assertions.*;

class WireMapSurveyTest {
    private static byte[] layer(int kind){
        var slice=new byte[WIDTH*WIDTH];
        Arrays.fill(slice,(byte)kind);
        return slice;
    }

    @Test void unknownIsNotAnOpenFaceAndFlatSurfacesUseASparseWorldGrid(){
        assertEquals(0,edge(1,1,0,-1,0,0));
        assertEquals(0,edge(1,1,0,0,-5,0));
        assertEquals(1,edge(1,1,0,0,-4,2));
        assertEquals(3,edge(1,3,0,0,-5,2));
        assertEquals(2,edge(2,0,0,0,1,2));
        assertEquals(0,edge(1,1,1,1,0,0));
    }

    @Test void caveKeepsBothPlanesAndRemovesLostDataWithoutAFalseWall(){
        var map=new WireMapSurvey();
        map.reset(new BlockPos(-983,80_123,-55));
        map.accept(H-1,layer(1));
        assertTrue(map.terrain().isEmpty());
        for(int i=0;i<4;i++)map.accept(H+i,layer(0));
        map.accept(H+4,layer(3));
        var old=map.terrain();
        assertTrue(old.stream().anyMatch(e->e.kind()==1&&e.y1()==0&&e.x2()-e.x1()==WIDTH));
        assertTrue(old.stream().anyMatch(e->e.kind()==3&&e.y1()==4&&e.z2()-e.z1()==WIDTH));
        assertFalse(map.accept(H+4,layer(3)));
        assertSame(old,map.terrain());
        map.accept(H+4,layer(-1));
        assertTrue(map.terrain().stream().noneMatch(e->e.kind()==3));
    }

    @Test void aTallPillarKeepsOneGridRingAndAnEditSplitsIt(){
        var map=new WireMapSurvey();
        map.reset(BlockPos.ORIGIN);
        for(int y=H-1;y<=H+6;y++){
            var slice=layer(0);
            if(y>=H&&y<H+6)slice[R*WIDTH+R]=3;
            map.accept(y,slice);
        }
        assertEquals(16,map.terrain().size());  // 12 outer edges and the y=4 grid ring
        assertEquals(4,map.terrain().stream().filter(e->e.y2()-e.y1()==6).count());
        map.accept(H+2,layer(0));
        assertEquals(28,map.terrain().size());
        assertFalse(map.terrain().stream().anyMatch(e->e.y1()<2&&e.y2()>2));
    }

    @Test void denseTerrainNeverExceedsTheDrawLimit(){
        var map=new WireMapSurvey();
        map.reset(BlockPos.ORIGIN);
        for(int y=0;y<LEVELS;y++){
            var slice=layer(0);
            for(int i=0;i<slice.length;i++)slice[i]=(byte)((i+i/WIDTH+y)&1);
            map.accept(y,slice);
        }
        assertEquals(1800,map.terrain().size());
    }
}
