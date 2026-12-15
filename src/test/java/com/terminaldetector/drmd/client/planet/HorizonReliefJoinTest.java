package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HorizonReliefJoinTest {
    private static final int MATERIAL = 0x886644;
    private static final int EYE = 400;

    @Test void cutAcrossNegativeLodJoinSurvivesMaxMipAndIncrementalRepair() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.apply(17, List.of(), List.of());
            var join = mesh().patches.stream().filter(p -> p.pitch()==16 && p.nextPitch()==32)
                    .findFirst().orElseThrow();
            int x = join.outer().minX();
            int u = SectionKey.cellInSection(x,0);
            long key = SectionKey.of(0, SectionKey.sectionOf(x,0), 0);
            var fine = new SurfaceSection();
            for (int a=0; a<32; a++) for (int b=0; b<32; b++) fine.set(a,b,80,MATERIAL);
            // The four cells touching (x,64) are low. Each surrounding 32-block
            // parent still has three high cells and reports exactly 80.
            for (int a=u-1; a<=u; a++) for (int b=3; b<=4; b++) fine.set(a,b,40,MATERIAL,1,0L);
            state.acceptSection(key, fine.toBytes());
            var carved = mesh();
            assertEquals(80, state.readForMesh().height(x,64,1));
            checkVertex(carved,x,64,39.75);
            checkVertex(carved,x-8,56,39.75);
            // Quarter-edge points of the coarse patch and the fine midpoint
            // lie on one segment to the unchanged next coarse corner.
            checkVertex(carved,x,72,49.8125);
            checkVertex(carved,x,80,59.875);
            checkVertex(carved,x,88,69.9375);
            checkVertex(carved,x,96,80);

            for (int a=u-1; a<=u; a++) for (int b=3; b<=4; b++) fine.set(a,b,80,MATERIAL);
            state.acceptSection(key, fine.toBytes());
            var repaired = PlanetSurfaceMesh.build(17,0,EYE,0,0,350,Set.of(),List.of(),true,carved,new long[]{key});
            checkVertex(repaired,x,64,80);
            assertArrayEquals(mesh().positions,repaired.positions);
        } finally {
            state.clear();
        }
    }

    @Test void roofsOppositeTheJoinDoNotLiftGroundAndStaleQuartetsAreRejected() {
        var sections = new HashMap<Long, SurfaceSection>();
        for (int sx=-1; sx<=0; sx++) for (int sz=-1; sz<=0; sz++) {
            int u = SectionKey.cellInSection(sx*32,0), v = SectionKey.cellInSection(sz*32,0);
            var fine = new SurfaceSection();
            for (int a=0; a<2; a++) for (int b=0; b<2; b++) fine.set(u+a,v+b,64,MATERIAL);
            fine.set(u+1+sx,v+1+sz,128,MATERIAL);
            var parent = new SurfaceSection();
            parent.mipFrom(fine,sx&1,sz&1);
            sections.put(SectionKey.of(0,sx,sz),fine);
            sections.put(SectionKey.of(1,sx,sz),parent);
        }
        var reader = new MeshSurfaceReader(sections::get,null,null);
        assertEquals(64, reader.refinedCorner(0,0,1));
        assertEquals(128, reader.height(0,0,1));
        var edited = new SurfaceSection();
        edited.set(0,0,128,MATERIAL,0,1L);
        var original = sections.put(SectionKey.of(1,0,0),edited);
        var stale = new MeshSurfaceReader(sections::get,null,null);
        assertTrue(Double.isNaN(stale.refinedCorner(0,0,1)));
        assertNull(stale.steepChildren(0,0,1));
        sections.put(SectionKey.of(1,0,0),original);
        sections.remove(SectionKey.of(0,-1,0));
        var partial = new MeshSurfaceReader(sections::get,null,null);
        assertTrue(Double.isNaN(partial.refinedCorner(0,0,1)));
    }

    private static PlanetSurfaceMesh mesh() {
        return PlanetSurfaceMesh.build(17,0,EYE,0,0,350,Set.of(),List.of(),true);
    }

    private static void checkVertex(PlanetSurfaceMesh mesh,int x,int z,double y) {
        int count = 0;
        for (int i=0; i<mesh.positions.length; i+=3) {
            if (mesh.positions[i]!=x || mesh.positions[i+2]!=z) continue;
            assertEquals(y, mesh.positions[i+1]+EYE);
            count++;
        }
        assertTrue(count>0, "missing vertex at "+x+","+z);
    }
}
