package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.client.planet.SurveyPatch;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EarthObservationMeshTest {
    @Test
    void preservesTheMeasuredFootprintAcrossZero() {
        var mesh = EarthObservationMesh.sample(-128, -128, 16, -64, 320,
                (x, z) -> x >= -32 && x < 48 && z >= -32 && z < 48 ? (short) 70 : SurfaceSection.NO_HEIGHT,
                (x, z) -> 0x4c7638);
        var patches = patches(mesh);

        assertEquals(25, patches.size());
        assertEquals(80 * 80, patches.size() * EarthObservationMesh.CELL_SIZE * EarthObservationMesh.CELL_SIZE);
        assertTrue(patches.stream().allMatch(patch -> patch.x() >= -32 && patch.x() < 48
                && patch.z() >= -32 && patch.z() < 48));
    }

    @Test
    void smoothsSharedEdgesWithoutCoveringMissingAndOrbitalCells() {
        var mesh = EarthObservationMesh.sample(0, 0, 2, -64, 320, (x, z) -> {
            if (z == 0) return x == 0 ? (short) 64 : (short) 72;
            return x == 0 ? (short) 2100 : SurfaceSection.NO_HEIGHT;
        }, (x, z) -> x == 0 ? 0x4c7638 : 0x535f3c);

        assertEquals(List.of(
                new Patch(0, 0, 0x4c7638, 64, 64, 68, 68),
                new Patch(16, 0, 0x535f3c, 68, 68, 72, 72)), patches(mesh));
    }

    @Test
    void adjacentCarvedPeaksKeepTheirSubBlockSharedEdge() {
        var mesh = EarthObservationMesh.sample(0, 0, 2, -64, 320,
                (x, z) -> z != 0 ? SurfaceSection.NO_HEIGHT : x == 0 ? 64.25f : 64.5f,
                (x, z) -> 0x123456);
        assertEquals(List.of(
                new Patch(0, 0, 0x123456, 64.25f, 64.25f, 64.375f, 64.375f),
                new Patch(16, 0, 0x123456, 64.375f, 64.375f, 64.5f, 64.5f)), patches(mesh));
    }

    @Test
    void editsAndRevokedObservationsChangeTheMesh() {
        var original = EarthObservationMesh.sample(0, 0, 1, -64, 320, (x, z) -> (short) 96, (x, z) -> 0x555555);
        var edited = EarthObservationMesh.sample(0, 0, 1, -64, 320, (x, z) -> (short) 70, (x, z) -> 0x4c7638);
        var revoked = EarthObservationMesh.sample(0, 0, 1, -64, 320, (x, z) -> SurfaceSection.NO_HEIGHT, (x, z) -> 0);

        assertFalse(original.sameSurface(edited));
        assertFalse(edited.sameSurface(revoked));
        assertTrue(patches(revoked).isEmpty());
    }

    @Test void localDepressionSurvivesWithFlatNeighbourAndSharedEndpoints() {
        var detailed = EarthObservationMesh.sample(-16, -16, 2, -64, 320,
                (x,z) -> 80, (x,z) -> 0x888888, (x,z) -> x == -16 && z == -16 ? 256L : 0L);
        var pieces = new ArrayList<Patch>();
        int[] area = {0};
        detailed.forEachFacet((x,z,width,depth,rgb,nw,sw,se,ne) -> {
            area[0] += width*depth;
            if (x>=0 || z>=0) {
                assertEquals(16,width);
                assertEquals(16,depth);
            }
            pieces.add(new Patch(x,z,rgb,nw,sw,se,ne));
        });
        assertEquals(32*32,area[0],"the subdivided cell never overlaps its neighbours");
        assertEquals(12, pieces.size());
        assertEquals(79f, pieces.getFirst().southeast());
        assertTrue(pieces.getFirst().colour() < 0x888888);
        assertEquals(0x888888, pieces.get(2).colour());
        assertEquals(pieces.get(2).northeast(), pieces.get(9).northwest());
        assertEquals(pieces.get(8).southeast(), pieces.get(9).southwest());
        assertEquals((3*pieces.get(9).northwest() + pieces.get(9).southwest()) / 4, pieces.get(2).southeast());
    }

    @Test void allFourCutDepthsMatchTheGroundSurveyDuringHandoff() {
        var mesh = EarthObservationMesh.sample(0,0,1,-64,320,
                (x,z) -> 74.75f,(x,z) -> 0x997744,(x,z) -> 0x0300_0200_0100_0000L);
        var facets = new ArrayList<Patch>();
        mesh.forEachFacet((x,z,width,depth,rgb,nw,sw,se,ne) -> facets.add(new Patch(x,z,rgb,nw,sw,se,ne)));
        var centre = facets.get(4);
        assertEquals(4,centre.x());
        assertEquals(4,centre.z());
        assertEquals(74.75f,centre.northwest());
        assertEquals(73.75f,centre.northeast());
        assertEquals(72.75f,centre.southwest());
        assertEquals(71.75f,centre.southeast());
        assertEquals(com.terminaldetector.drmd.world.store.SurfaceRelief.shade(0x997744,384),centre.colour());
    }

    @Test void aMeasuredRoofKeepsItsExactGroundLodElevationAndRim() {
        var mesh = EarthObservationMesh.sample(-16,-16,3,-64,320,
                (x,z) -> x==0 && z==0 ? 160.75f : 64f,(x,z) -> 0x665544);
        var facets = new ArrayList<Patch>();
        mesh.forEachFacet((x,z,width,depth,rgb,nw,sw,se,ne) ->
                facets.add(new Patch(x,z,rgb,nw,sw,se,ne)));
        assertEquals(12,facets.size());
        var roof=facets.get(4);
        assertEquals(160.75f,roof.southeast());
        assertEquals(88.1875f,roof.northwest());
        assertEquals(roof.northwest(),facets.get(3).northeast());
        assertEquals(0x665544,roof.colour());
    }

    @Test void fullCellCraterKeepsItsMeasuredFloorAndJoinedRim() {
        var mesh = EarthObservationMesh.sample(-16, -16, 3, -64, 320,
                (x,z) -> x == 0 && z == 0 ? 40 : 80, (x,z) -> 0x888888);
        var facets = new ArrayList<Patch>();
        mesh.forEachFacet((x,z,width,depth,rgb,nw,sw,se,ne) -> facets.add(new Patch(x,z,rgb,nw,sw,se,ne)));
        assertEquals(17, facets.size(), "only the crater needs nine facets");
        Patch west = facets.get(3), floor = facets.get(4);
        assertEquals(40, floor.southeast());
        assertEquals(70, floor.northwest());
        assertEquals(west.northeast(), floor.northwest());
        assertEquals((west.northeast()+west.southeast())/2, floor.southwest());
        assertTrue(floor.colour() < west.colour(), "a stone-on-stone crater is visible");
    }

    @Test void denseReliefMovesTheDetailBudgetToThePilotWithoutChangingCoverage() {
        var mesh = EarthObservationMesh.sample(-512,-512,64,-64,320,
                (x,z) -> 80,(x,z) -> 0x556677,(x,z) -> 256L);
        var southEast = mesh.detailPlan(480,480);
        assertFalse(southEast.needsMove(479.99,480.01));
        assertFalse(southEast.needsMove(417,480));
        assertTrue(southEast.needsMove(416,480));
        assertTrue(southEast.sameSelection(mesh.detailPlan(479.99,480.01)));
        var updated = EarthObservationMesh.sample(-512,-512,64,-64,320,
                (x,z) -> 80,(x,z) -> 0x556677,(x,z) -> x==0 && z==0 ? 512L : 256L);
        var refreshed = updated.detailPlan(425,480,southEast);
        assertTrue(refreshed.sameSelection(southEast),"a terrain edit must not move the detail centre");
        assertTrue(refreshed.needsMove(416,480),"edits do not reset the pilot's movement threshold");
        var northWest = mesh.detailPlan(-480,-480,southEast);
        assertFalse(southEast.sameSelection(northWest));
        assertNearest(mesh,southEast,480,480);
        assertNearest(mesh,northWest,-480,-480);
    }

    private static void assertNearest(EarthObservationMesh mesh, EarthObservationMesh.DetailPlan plan,
                                      int eyeX, int eyeZ) {
        int[] coverage = {0,0};
        int[] limits = {0,Integer.MAX_VALUE};
        mesh.forEachFacet(plan,(x,z,width,depth,rgb,nw,sw,se,ne) -> {
            coverage[0] += width*depth;
            if (Math.floorMod(x,16)!=0 || Math.floorMod(z,16)!=0) return;
            int dx=x+8-eyeX, dz=z+8-eyeZ;
            int dist=dx*dx+dz*dz;
            if (width==4) {
                coverage[1]++;
                limits[0] = Math.max(limits[0],dist);
            } else {
                limits[1] = Math.min(limits[1],dist);
            }
        });
        assertEquals(1024*1024,coverage[0]);
        assertEquals(SurveyPatch.MAX_DETAILED,coverage[1]);
        assertTrue(limits[0]<=limits[1],"no farther patch displaced a nearer one");
    }

    @Test void sparseOrInvisibleMeasurementsNeverTriggerMovementReuploads() {
        var mesh = EarthObservationMesh.sample(1008,0,2,-64,320,
                (x,z) -> 70,(x,z) -> 0x778899,(x,z) -> 256L);
        var plan = mesh.detailPlan(-65536,65536);
        assertFalse(plan.needsMove(65536,-65536));
        int[] area = {0};
        mesh.forEachFacet(plan,(x,z,w,d,rgb,nw,sw,se,ne) -> area[0] += w*d);
        assertEquals(16*32,area[0],"fully transparent cells are excluded");
    }

    private static List<Patch> patches(EarthObservationMesh mesh) {
        List<Patch> output = new ArrayList<>();
        mesh.forEachPatch((x, z, colour, nw, sw, se, ne) -> output.add(new Patch(x, z, colour, nw, sw, se, ne)));
        return output;
    }

    private record Patch(int x, int z, int colour, float northwest, float southwest, float southeast, float northeast) {}
}
