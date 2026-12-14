package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.LogAxis;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridBranchJointTest {
    private static final LogAxis[] AXES={LogAxis.X,LogAxis.Y,LogAxis.Z};
    private static final int[] STEP={1,9,3};

    private static HybridMesh elbow(int axis,int sign,boolean branch,boolean continued) {
        var blocks=new Block[27];
        Arrays.fill(blocks,Block.AIR);
        int shift=sign*STEP[axis];
        int root=branch ? 13-shift : 13;
        int trunk=(axis+1)%3;
        blocks[root]=new Block(-1,true,false,true,List.of(),AXES[trunk]);
        if (continued) blocks[root+STEP[trunk]]=blocks[root];
        blocks[root+shift]=new Block(-1,true,false,true,List.of(),AXES[axis]);
        return new HybridMesh(new HybridMesh.Neighbourhood(List.of(blocks)));
    }

    private static Point sample(HybridMesh mesh,int axis,int x,int y,int z) {
        if (axis==0) return mesh.vertex(x,y,z);
        var p=axis==1 ? mesh.vertex(z,x,y) : mesh.vertex(y,z,x);
        return axis==1 ? new Point(p.y(),p.z(),p.x()) : new Point(p.z(),p.x(),p.y());
    }

    @Test void everyElbowIsMirrorSymmetricAndSharesItsQuarterGridWithTheBranch() {
        for (int axis=0;axis<3;axis++) {
            var east=elbow(axis,1,false,false);
            var west=elbow(axis,-1,false,false);
            var limb=elbow(axis,1,true,false);
            var continued=elbow(axis,1,false,true);
            for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) {
                Point a=sample(east,axis,4,y,z), b=sample(west,axis,0,y,z), c=sample(limb,axis,0,y,z);
                assertEquals(1,a.x()+b.x(),1e-12);
                assertEquals(a.y(),b.y(),1e-12);
                assertEquals(a.z(),b.z(),1e-12);
                assertEquals(a.x(),1+c.x(),1e-12);
                assertEquals(a.y(),c.y(),1e-12);
                assertEquals(a.z(),c.z(),1e-12);
                assertEquals(a,sample(continued,axis,4,y,z),"same cylinder cannot pull twice");
            }
            assertEquals(new Point(.9375,.9375,.5),sample(east,axis,4,4,2));
        }
    }

    private static Point northNormal(HybridMesh mesh,int x) {
        return mesh.faces().stream().filter(f -> f.direction()==2)
                .flatMap(f -> f.vertices().stream())
                .filter(v -> v.texturePosition().equals(new Point(x,0,0)))
                .findFirst().orElseThrow().normal();
    }

    @Test void matchingBarkGradientAndCollisionReachThroughTheTurn() {
        var trunk=elbow(0,1,false,false);
        var limb=elbow(0,1,true,false);
        Point n=northNormal(trunk,1);
        assertEquals(n,northNormal(limb,0));
        assertEquals(1/Math.sqrt(6),n.x(),1e-12);
        assertEquals(-n.x(),n.y(),1e-12);
        assertEquals(-2*n.x(),n.z(),1e-12);
        assertNotEquals(0L,HybridCellRaster.ownerAt(trunk,-1,.90,.90,.5));
        assertNotEquals(0L,HybridCellRaster.ownerAt(limb,-1,.02,.5,.5));
        assertEquals(0L,HybridCellRaster.ownerAt(trunk,-1,.97,.02,.02));
    }
}
