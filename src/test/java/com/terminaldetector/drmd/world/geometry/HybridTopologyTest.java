package com.terminaldetector.drmd.world.geometry;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridTopologyTest {
    // Reference: independently walk all twelve edges of the incident cube,
    // averaging their midpoints relative to the central lattice vertex.
    @Test void allIncidentOccupanciesRespectMixedHardnessAndPinnedCorners() {
        var reliefs = HybridMaterialPolicy.Relief.values();
        for (int mask=0;mask<256;mask++) {
            var blocks = new HybridMesh.Block[27];
            Arrays.fill(blocks, HybridMesh.Block.AIR);
            double hardness=0;
            for (int i=0;i<8;i++) {
                var relief=reliefs[i%reliefs.length];
                boolean solid=(mask & (1<<i))!=0;
                if (solid) hardness+=relief.smoothing();
                int p=13+(i&1)+3*((i>>1)&1)+9*(i>>2);
                blocks[p]=new HybridMesh.Block(solid ? -1:0,true,false,solid,List.of(),HybridMesh.LogAxis.NONE,relief);
            }
            int[] sums=new int[3];
            int count=0;
            for (int i=0;i<8;i++) for (int d=1;d<=4;d*=2) {
                if ((i&d)!=0 || ((mask>>i)&1)==((mask>>(i+d))&1)) continue;
                for (int k=0;k<3;k++) if (d!=(1<<k)) sums[k]+=((i>>k)&1)*2-1;
                count++;
            }
            int n=Integer.bitCount(mask);
            int pair=n==2?mask:n==6?255-mask:0;
            boolean adjacent=false;
            for (int i=0;i<8;i++) for (int j=i+1;j<8;j++)
                if ((pair&(1<<i))!=0 && (pair&(1<<j))!=0 && Integer.bitCount(i^j)==1) adjacent=true;
            double scale=count==0?0:(adjacent?.5:.375)*hardness/(n*count);
            var expected=new HybridMesh.Point(1+sums[0]*scale,1+sums[2]*scale,1+sums[1]*scale);
            var mesh=new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
            assertEquals(expected,mesh.vertex(4,4,4),"occupancy "+mask);
            blocks[26]=new HybridMesh.Block(-1,false,true,true);
            var pinned=new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
            assertEquals(new HybridMesh.Point(1,1,1),pinned.vertex(4,4,4));
        }
    }

    private static HybridMesh rib(int axis, int origin, boolean anchor) {
        var blocks = new HybridMesh.Block[27];
        Arrays.fill(blocks, HybridMesh.Block.AIR);
        for (int along=-1; along<=1; along++) {
            int i = 13 + along * (axis == 0 ? 1 : axis == 1 ? 9 : 3);
            var material = (origin+along)%2 == 0 ? HybridMaterialPolicy.Relief.SOFT : HybridMaterialPolicy.Relief.HARD;
            blocks[i] = new HybridMesh.Block(-1,true,false,true,List.of(),HybridMesh.LogAxis.NONE,material);
        }
        if (anchor) blocks[10] = new HybridMesh.Block(-1,false,true,true);
        return new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
    }

    @Test void aNarrowRockRibRoundsAcrossMixedMaterialsAndAllThreeSectionPlanes() {
        for (int axis = 0; axis < 3; axis++) {
            var left = rib(axis,-17,false);
            var right = rib(axis,-16,false);
            var start = axis == 0 ? left.vertex(4,0,0) : axis == 1 ? left.vertex(0,4,0) : left.vertex(0,0,4);
            var middle = axis == 0 ? left.vertex(4,2,0) : axis == 1 ? left.vertex(2,4,0) : left.vertex(2,0,4);
            double corner = axis == 2 ? start.y() : start.z();
            double arc = axis == 2 ? middle.y() : middle.z();
            assertEquals((.5-corner) * Math.sqrt(2), .5-arc, 1e-12);
            assertTrue(arc > 0 && arc < corner);
            assertTrue(left.faces().stream().flatMap(f -> f.vertices().stream()).anyMatch(v -> v.position().equals(middle)));
            assertTrue(left.collisionCells().stream().anyMatch(c -> c.vertices().contains(middle)));
            for (int u=0;u<=4;u++) for (int v=0;v<=4;v++) {
                var a = axis == 0 ? left.vertex(4,u,v) : axis == 1 ? left.vertex(u,4,v) : left.vertex(u,v,4);
                var b = axis == 0 ? right.vertex(0,u,v) : axis == 1 ? right.vertex(u,0,v) : right.vertex(u,v,0);
                assertEquals(a.x(),b.x()+(axis==0?1:0),1e-12);
                assertEquals(a.y(),b.y()+(axis==1?1:0),1e-12);
                assertEquals(a.z(),b.z()+(axis==2?1:0),1e-12);
            }
        }
    }

    @Test void roundedShoulderHasACollisionOwnerAndAHardInterfaceStaysPinned() {
        var rounded = rib(1,-17,false);
        long owner = HybridCellRaster.ownerAt(rounded,-1L,.5,.875,.18);
        assertNotEquals(0L,owner);
        assertEquals(0L,HybridCellRaster.ownerAt(rounded,-1L,.5,.875,.02));
        var pinned = rib(1,-17,true);
        for (int y=0;y<=4;y++) for (int x=0;x<=4;x++)
            assertEquals(new HybridMesh.Point(x*.25,y*.25,0),pinned.vertex(x,y,0));
    }

    @Test void faceOcclusionIsVisualOnly() {
        var visible = new HybridMesh.Block(-1,true,false,false);
        var hidden = new HybridMesh.Block(-1,true,false,true);
        var blocks = new HybridMesh.Block[27];
        Arrays.fill(blocks,HybridMesh.Block.AIR);
        blocks[13]=blocks[14]=visible;
        var a = new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
        blocks[13]=blocks[14]=hidden;
        var b = new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
        assertNotEquals(a.faces(), b.faces());
        assertEquals(a.collisionCells(), b.collisionCells());
        assertNotEquals(visible.hashCode(),hidden.hashCode());
    }
}
