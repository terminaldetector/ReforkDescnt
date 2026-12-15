package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PanelContourTest {
    private static HybridMesh.Block plate(long mask) {
        return new HybridMesh.Block(mask,false,true,true,List.of(),HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE,true);
    }

    private static HybridMesh mesh(long mask, HybridMesh.Block left, HybridMesh.Block right) {
        var area=new ArrayList<>(Collections.nCopies(27,HybridMesh.Block.AIR));
        area.set(12,left); area.set(13,plate(mask)); area.set(14,right);
        return new HybridMesh(new HybridMesh.Neighbourhood(area));
    }

    private static final long RAMP=MicroGrid.build((x,y,z)->y<=z);
    private static final HybridMesh.Block AIR=HybridMesh.Block.AIR;

    @Test void inclinedFacesDoNotChangeCollisionOrTerrain() {
        var mesh=mesh(RAMP,AIR,AIR);
        var boxes=mesh.collisionCells();
        var rigid=mesh.faces();
        int inclined=0;
        for(var face:mesh.bodyFaces()) {
            var n=face.vertices().getFirst().normal();
            assertEquals(1,n.x()*n.x()+n.y()*n.y()+n.z()*n.z(),1e-9);
            assertTrue((switch(face.direction()/2) {case 0 -> n.y(); case 1 -> n.z(); default -> n.x();})
                    * (face.direction()%2==0?-1:1)>0);
            if (n.y()>.2 && n.z()<-.2) inclined++;
            for (var v:face.vertices()) {
                var p=v.position(); var t=v.texturePosition();
                assertTrue(Math.abs(p.x()-t.x())<=5./64 && Math.abs(p.y()-t.y())<=5./64 && Math.abs(p.z()-t.z())<=5./64);
            }
        }
        assertTrue(inclined>0);
        assertEquals(boxes,mesh.collisionCells());
        assertEquals(rigid,mesh.faces());
    }

    private static Map<HybridMesh.Point,HybridMesh.Point> seam(HybridMesh mesh,int x) {
        var points=new HashMap<HybridMesh.Point,HybridMesh.Point>();
        var offset=new HybridMesh.Point(-x,0,0);
        for(var face:mesh.bodyFaces()) for(var vertex:face.vertices()) {
            var tex=vertex.texturePosition();
            if (tex.x()!=x) continue;
            var p=vertex.position().plus(offset);
            var old=points.put(tex.plus(offset),p);
            if(old!=null) assertEquals(old,p);
        }
        assertFalse(points.isEmpty());
        return points;
    }

    @Test void adjacentMasksShareExactEdgeAndFullSocketsPinTheSeam() {
        var left=seam(mesh(RAMP,AIR,plate(RAMP)),1);
        var right=seam(mesh(RAMP,plate(RAMP),AIR),0);
        assertEquals(left,right);
        assertTrue(left.entrySet().stream().anyMatch(e->!e.getKey().equals(e.getValue())));
        var socket=new HybridMesh.Block(MicroGrid.FULL,false,true,true);
        seam(mesh(RAMP,AIR,socket),1).forEach((uv,p)->assertEquals(uv,p));
    }
}
