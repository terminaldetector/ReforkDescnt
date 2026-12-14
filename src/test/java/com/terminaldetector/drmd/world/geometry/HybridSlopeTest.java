package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridSlopeTest {
    private static HybridMesh ramp(int origin, Relief west, Relief east) {
        var blocks=new ArrayList<Block>(27);
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) for (int x=-1;x<=1;x++) {
            var material=origin+x < -16 ? west : east;
            blocks.add(y<=z ? new Block(-1,true,false,true,List.of(),HybridMesh.LogAxis.NONE,material)
                    : Block.AIR);
        }
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks));
    }

    private static Point[] strip(HybridMesh mesh,int x,boolean top) {
        var points=new Point[5];
        for (int i=0;i<=4;i++) points[i]=top ? mesh.vertex(x,4,i) : mesh.vertex(x,i,0);
        return points;
    }

    // Differentiate the actual quarter samples without using the mesh's
    // internal tangent coefficients. Exact for any cubic on a unit interval.
    private static Point derivative(Point[] p,int sample) {
        int[] weights=switch(sample) {
            case 0 -> new int[]{-22,36,-18,4,0};
            case 2 -> new int[]{1,-8,0,8,-1};
            case 4 -> new int[]{0,-4,18,-36,22};
            default -> throw new IllegalArgumentException();
        };
        double y=0,z=0;
        for (int i=0;i<5;i++) {
            y+=weights[i]*p[i].y();
            z+=weights[i]*p[i].z();
        }
        return new Point(0,y/3,z/3);
    }

    private static Point normal(HybridMesh mesh,int x,boolean top) {
        Point mid=top ? new Point(x*.25,1,.5) : new Point(x*.25,.5,0);
        return mesh.faces().stream().filter(f->f.direction()==(top?1:2))
                .flatMap(f->f.vertices().stream()).filter(v->v.texturePosition().equals(mid))
                .findFirst().orElseThrow().normal();
    }

    @Test void successiveLedgesMatchTangentsAtTheLipOnBothSoftAndHardGround() {
        for (var material:List.of(Relief.SOFT, Relief.HARD)) {
            var mesh=ramp(-17,material,material);
            var front=strip(mesh,4,false);
            var top=strip(mesh,4,true);
            Point incoming=derivative(front,4),outgoing=derivative(top,0);
            assertEquals(incoming.y(),outgoing.y(),1e-12);
            assertEquals(incoming.z(),outgoing.z(),1e-12);
            assertEquals(.5,incoming.y(),1e-12);
            assertEquals(.5,incoming.z(),1e-12);
            for (var strip:List.of(front,top)) for (int i=1;i<5;i++) {
                assertTrue(strip[i].y()>strip[i-1].y());
                assertTrue(strip[i].z()>strip[i-1].z());
            }
        }
    }

    @Test void shadingAndCollisionFollowTheSameMixedMaterialCurveAtANegativeSectionSeam() {
        var a=ramp(-17,Relief.SOFT,Relief.HARD);
        var b=ramp(-16,Relief.SOFT,Relief.HARD);
        for (boolean top:List.of(true,false)) {
            Point[] left=strip(a,4,top), right=strip(b,0,top);
            for (int i=0;i<5;i++) {
                assertEquals(left[i].x(),right[i].x()+1,1e-12);
                assertEquals(left[i].y(),right[i].y(),1e-12);
                assertEquals(left[i].z(),right[i].z(),1e-12);
            }
            assertTrue(a.collisionCells().stream().anyMatch(c->c.vertices().contains(left[1])));
            var n=normal(a,4,top);
            assertEquals(n,normal(b,0,top));
            var d=derivative(left,2);
            assertEquals(0,n.y()*d.y()+n.z()*d.z(),1e-12);
            assertTrue(n.y()>0 && n.z()<0);
        }
    }

    @Test void alreadyPlanarFortyFiveDegreeGroundKeepsTwoMergedFaces() {
        var planar=ramp(-16,Relief.DENSE,Relief.DENSE);
        assertEquals(2,planar.faces().size());
    }
}
