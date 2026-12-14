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
