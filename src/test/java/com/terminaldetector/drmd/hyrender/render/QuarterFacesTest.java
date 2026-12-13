package com.terminaldetector.drmd.hyrender.render;

import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.ThermalBore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class QuarterFacesTest {
    @Test void packedFacesMatchSixNeighbourSamplingInTextureOrder() {
        var random=new Random(47123);
        for (int n=0;n<256;n++) {
            long mask=n==0?MicroGrid.FULL:random.nextLong(), adjacent=random.nextLong();
            for (int d=0;d<6;d++) {
                long exposed=QuarterFaces.exposed(mask,adjacent,d);
                int step=(d&1)==0?-1:1;
                for (int s=0;s<4;s++) {
                    int expected=0;
                    for (int v=0;v<4;v++) for (int u=0;u<4;u++) {
                        int x=d<4?u:s, y=d<2?s:v, z=d<2?v:d<4?s:u;
                        if (!MicroGrid.get(mask,x,y,z)) continue;
                        if (d<2) y+=step;
                        else if (d<4) z+=step;
                        else x+=step;
                        long cells=MicroGrid.inRange(x,y,z)?mask:adjacent;
                        if (!MicroGrid.get(cells,x&3,y&3,z&3)) expected |= 1 << (v*4+u);
                    }
                    assertEquals(expected,QuarterFaces.slice(exposed,d,s));
                }
            }
        }
    }

    @Test void everyPlaneIsTiledExactlyOnceWithoutBridgingHoles() {
        assertEquals(0,QuarterFaces.rectangle(0));
        for (int bits=1;bits<=0xffff;bits++) {
            int rect=QuarterFaces.rectangle(bits);
            assertEquals(Integer.lowestOneBit(bits),Integer.lowestOneBit(rect));
            assertEquals(rect,rect&bits);
            int first=Integer.numberOfTrailingZeros(rect), last=31-Integer.numberOfLeadingZeros(rect);
            int width=(last&3)-(first&3)+1;
            assertTrue(width>0);
            int expected=0;
            for (int row=first;row<=last;row+=4) expected|=((1<<width)-1)<<row;
            assertEquals(expected,rect);
        }
        // A narrow overhang should not force the main wall into fragmented strips.
        assertEquals(0x7777,QuarterFaces.rectangle(0x777f));
    }

    private static HybridMesh.Block rigid(long cells) {
        return new HybridMesh.Block(cells,false,true,true,List.of(),HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE,true);
    }

    private static HybridMesh pair(HybridMesh.Block a, HybridMesh.Block b, int centre) {
        var blocks=new ArrayList<>(Collections.nCopies(27,HybridMesh.Block.AIR));
        blocks.set(13-centre,a);
        blocks.set(14-centre,b);
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks));
    }

    @Test void joinedWallHasOnlyItsTrueExposedFacesAndOpenBore() {
        var frame=rigid(MicroGrid.build((x,y,z)->y==0||z==0||y==3||z==3));
        var mesh=pair(frame,frame,0);
        var faces=mesh.faces();
        assertEquals(12,faces.size()); // 4 outside, 4 inside and 4 at the open end.
        int cells=0;
        for (var face:faces) {
            assertNotEquals(5,face.direction(),"hidden joint");
            for (var vertex:face.vertices()) {
                assertEquals(vertex.texturePosition(),vertex.position());
                assertEquals(new HybridMesh.Point(0,0,0),vertex.normal(),"use geometric face normal");
            }
            var a=face.vertices().getFirst().position();
            var c=face.vertices().get(2).position();
            double dx=Math.abs(a.x()-c.x()), dy=Math.abs(a.y()-c.y()), dz=Math.abs(a.z()-c.z());
            cells+=(int)((dx*dy+dx*dz+dy*dz)*16);
            if (face.direction()==4) {
                assertTrue(Math.max(a.y(),c.y())<=.25||Math.min(a.y(),c.y())>=.75
                        ||Math.max(a.z(),c.z())<=.25||Math.min(a.z(),c.z())>=.75);
            }
        }
        assertEquals(4*16+4*8+12,cells);
    }

    @Test void rigidQuarterLatticePinsColdCutsThermalRimsAndBarkOnBothSides() {
        var frame=rigid(MicroGrid.clear(-1,3,1,1));
        var bore=new ThermalBore(0,.5,-1,0,.5,2,.5);
        for (var adjacent:List.of(
                new HybridMesh.Block(bore.mask(),true,false,true,List.of(bore)),
                new HybridMesh.Block(-1,true,false,true,List.of(),HybridMesh.LogAxis.Y),
                new HybridMesh.Block(MicroGrid.clear(-1,0,1,1),true,false,true))) {
            var left=pair(frame,adjacent,0);
            var right=pair(frame,adjacent,1);
            for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) {
                assertEquals(new HybridMesh.Point(1,y*.25,z*.25),left.vertex(4,y,z));
                assertEquals(new HybridMesh.Point(0,y*.25,z*.25),right.vertex(0,y,z));
            }
        }
    }
}
