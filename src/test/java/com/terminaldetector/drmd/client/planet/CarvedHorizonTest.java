package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceRelief;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CarvedHorizonTest {
    private final PlanetClientState state = PlanetClientState.INSTANCE;
    private static final int MATERIAL = 0x997744;
    private static final int EYE = 400;

    @BeforeEach void open() {
        state.clear();
        state.apply(17, List.of(), List.of());
    }

    @AfterEach void close() { state.clear(); }

    private PlanetSurfaceMesh mesh(boolean nativeOnly) {
        return PlanetSurfaceMesh.build(17, 0, EYE, 0, 0, 350, Set.of(), List.of(), nativeOnly);
    }

    @Test void quadrantDepthIsAppliedOnceAndTheSharedEdgeStaysOnItsNeighbour() {
        var tile = new SurfaceSection();
        long profile = 0x0300_0200_0100_0000L;
        tile.set(0, 0, 75, MATERIAL, 1, profile);
        tile.set(1, 0, 80, MATERIAL);
        state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
        assertEquals(profile, state.observedRelief(0, 0));
        assertEquals(74.75, state.observedSurfaceY(0, 0, 0));
        assertEquals(73.25, state.reliefY(0, 0));
        var actual = mesh(true);
        assertEquals(10, actual.quads, "nine replacement faces plus one unchanged neighbour");
        assertEquals(0xff000000 | MATERIAL, actual.colours[0]);
        assertEquals(0xff000000 | SurfaceRelief.shade(MATERIAL, 384f), actual.colours[4]);
        assertEquals(0xff000000 | SurfaceRelief.shade(MATERIAL, 768f), actual.colours[8]);
        assertEquals(74.75, vertex(actual, 4, 4));
        assertEquals(73.75, vertex(actual, 12, 4));
        assertEquals(72.75, vertex(actual, 4, 12));
        assertEquals(71.75, vertex(actual, 12, 12));
        for (int z : new int[]{0, 4, 12, 16}) assertEquals((73.25 + 80) / 2, vertex(actual, 16, z));

        state.apply(17, List.of(), List.of(), List.of(0L));
        var pending = mesh(true);
        assertArrayEquals(actual.positions, pending.positions);
        assertNotEquals(actual.colours[0], pending.colours[0]);
        state.apply(17, List.of(), List.of());
        assertArrayEquals(actual.colours, mesh(true).colours);
        tile.set(0, 0, 75, MATERIAL);
        state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
        assertEquals(2, mesh(true).quads);
    }

    @Test void measuredRoofSurvivesCornerSmoothingThenFallsWithTheBuilding() {
        long key=SectionKey.of(0,0,0);
        var tile = new SurfaceSection();
        for (int z=0;z<3;z++) for (int x=0;x<3;x++) tile.set(x,z,64,MATERIAL);
        tile.set(1,1,161,0x665544,1,0L);
        state.acceptSection(key,tile.toBytes());
        var tower=mesh(true);
        assertEquals(12,tower.quads,"one measured roof needs three extra faces");
        assertEquals(160.75,vertex(tower,24,24));
        assertEquals(88.1875,vertex(tower,16,16));
        assertEquals(88.1875,vertex(tower,16,24),"the boundary stays on the adjacent edge");
        assertEquals(0x665544,colourAt(tower,16,16));

        tile.set(1,1,85,0x224488,2,0L);
        state.acceptSection(key,tile.toBytes());
        var broken=PlanetSurfaceMesh.build(17,0,EYE,0,0,350,Set.of(),List.of(),true,tower,new long[]{key});
        assertEquals(84.5,vertex(broken,24,24));
        assertEquals(0x224488,colourAt(broken,16,16));
        assertArrayEquals(mesh(true).positions,broken.positions);

        tile.set(1,1,64,MATERIAL);
        state.acceptSection(key,tile.toBytes());
        var cleared=PlanetSurfaceMesh.build(17,0,EYE,0,0,350,Set.of(),List.of(),true,broken,new long[]{key});
        assertEquals(9,cleared.quads);
        assertArrayEquals(mesh(true).positions,cleared.positions);
    }

    @Test void aSignedCoarsePeakIsRetainedWithoutPromotingItIntoUnknownFineCells() {
        var ring=mesh(true).patches.stream().filter(p -> p.pitch()==32).findFirst().orElseThrow();
        int x=ring.inner().minX()-64;
        int u=SectionKey.cellInSection(x,1);
        var tile = new SurfaceSection();
        for (int v=0;v<3;v++) for (int a=u-1;a<=u+1;a++) tile.set(a,v,70,MATERIAL);
        tile.set(u,1,190,0x339944);
        state.acceptSection(SectionKey.of(1,SectionKey.sectionOf(x,1),0),tile.toBytes());
        var coarse=mesh(true);
        assertEquals(190,vertex(coarse,x+16,48));
        assertEquals(100,vertex(coarse,x,32));
        assertEquals(SurfaceSection.NO_HEIGHT,state.observedHeight(x+16,48,0));

        // One measured child is enough to pin the same roof in the parent,
        // without inventing samples in the other three quadrants.
        var fine=new SurfaceSection();
        fine.set(SectionKey.cellInSection(x+16,0),2,190,0x339944);
        state.acceptSection(SectionKey.of(0,SectionKey.sectionOf(x+16,0),0),fine.toBytes());
        tile.set(u-1,0,71,MATERIAL);
        state.acceptSection(SectionKey.of(1,SectionKey.sectionOf(x,1),0),tile.toBytes());
        var pinned=mesh(true);
        assertEquals(190,vertex(pinned,x+24,40));
        assertEquals(SurfaceSection.NO_HEIGHT,state.observedHeight(x+8,40,0));
    }

    @Test void aFlatExcavationKeepsItsFloorWhenAllFourRimCornersAreHigher() {
        var tile = new SurfaceSection();
        for (int z=0;z<3;z++) for (int x=0;x<3;x++) tile.set(x,z,80,MATERIAL);
        tile.set(1,1,40,MATERIAL);
        state.acceptSection(SectionKey.of(0,0,0),tile.toBytes());
        var actual = mesh(true);
        assertEquals(17,actual.quads);
        assertEquals(40,vertex(actual,20,20));
        assertEquals(40,vertex(actual,28,28));
        assertEquals(70,vertex(actual,16,16));
        assertEquals(70,vertex(actual,16,20));
        assertTrue((actual.colours[8]&0xffffff)<MATERIAL);
    }

    @Test void aLowerChildStillMovesInsideTheNextRingWhenThePeakIsUnchanged() {
        var ring = mesh(true).patches.stream().filter(p -> p.pitch()==32).findFirst().orElseThrow();
        int x = ring.inner().maxX()+32;
        int u = SectionKey.cellInSection(x,0);
        long key = SectionKey.of(0,SectionKey.sectionOf(x,0),0);
        var tile = new SurfaceSection();
        for (int z=0;z<2;z++) for (int a=0;a<2;a++) tile.set(u+a,z,80,MATERIAL);
        tile.set(u,0,40,0x995533);
        state.acceptSection(key,tile.toBytes());
        var actual = mesh(true);
        assertEquals(40,vertex(actual,x+8,8));
        assertEquals(80,vertex(actual,x+24,8));
        assertEquals(80,vertex(actual,x,0));
        assertEquals(0xff995533,actual.colours[0]);
        tile.set(u,0,63,0x123456);
        state.acceptSection(key,tile.toBytes());
        var changed = PlanetSurfaceMesh.build(17,0,EYE,0,0,350,Set.of(),List.of(),true,actual,new long[]{key});
        assertEquals(63,vertex(changed,x+8,8));
        assertEquals(0xff123456,changed.colours[0]);
        assertArrayEquals(mesh(true).positions,changed.positions);
        tile.set(u,0,80,MATERIAL);
        state.acceptSection(key,tile.toBytes());
        assertEquals(1,mesh(true).quads,"a repaired flat patch no longer needs extra geometry");
    }

    @Test void measuredCoastIsResolvedOnlyWithAllFourChildrenAndEnoughAngularSize() {
        var ring=mesh(true).patches.stream().filter(p -> p.pitch()==32).findFirst().orElseThrow();
        int x=ring.inner().minX()-128;
        int u=SectionKey.cellInSection(x,0);
        long key=SectionKey.of(0,SectionKey.sectionOf(x,0),0);
        var tile=new SurfaceSection();
        tile.set(u,0,64,0x1833cc);
        tile.set(u,1,64,0x2033cc);
        tile.set(u+1,0,64,0xddbb33);
        state.acceptSection(key,tile.toBytes());
        var partial=mesh(true);
        assertEquals(1,partial.quads);
        tile.set(u+1,1,64,0xccbb33);
        state.acceptSection(key,tile.toBytes());
        var coast=PlanetSurfaceMesh.build(17,0,EYE,0,0,350,Set.of(),List.of(),true,partial,new long[]{key});
        assertEquals(4,coast.quads);
        assertEquals(0x1833cc,colourAt(coast,x,0));
        assertEquals(0x2033cc,colourAt(coast,x,16));
        assertEquals(0xddbb33,colourAt(coast,x+16,0));
        assertEquals(0xccbb33,colourAt(coast,x+16,16));
        assertEquals(64,vertex(coast,x+16,16));
        assertArrayEquals(mesh(true).colours,coast.colours);
        // Rise enough for L1 to cover a different footprint. Place the same
        // complete patch in that ring and require the area average from orbit.
        var high=PlanetSurfaceMesh.build(17,0,20000,0,0,350,Set.of(),List.of(),true);
        var orbit=high.patches.stream().filter(p->p.pitch()==32).findFirst().orElseThrow();
        int far=orbit.inner().minX()-128;
        int a=SectionKey.cellInSection(far,0);
        var remote=new SurfaceSection();
        for (int i=0;i<2;i++) for (int j=0;j<2;j++) remote.set(a+i,j,64,tile.colour(u+i,j));
        state.acceptSection(SectionKey.of(0,SectionKey.sectionOf(far,0),0),remote.toBytes());
        high=PlanetSurfaceMesh.build(17,0,20000,0,0,350,Set.of(),List.of(),true);
        assertEquals(0x78777f,colourAt(high,far,0));
    }

    @Test void signedRingSeamApproachesTheAreaColourAndCoarserSlopeGradually() {
        var transition = mesh(true).patches.stream()
                .filter(p -> p.pitch()==16 && p.nextPitch()==32).findFirst().orElseThrow();
        int seam = transition.outer().minX();
        int sx = SectionKey.sectionOf(seam,0);
        var tile = new SurfaceSection();
        for (int z=0;z<32;z++) for (int x=0;x<32;x++)
            tile.set(x,z,80,(x&1)==0?0xff0000:0x0000ff);
        state.acceptSection(SectionKey.of(0,sx,0),tile.toBytes());
        var flat = mesh(true);
        assertEquals(0x7f007f,colourAt(flat,seam-32,32),"all four equal-height materials contribute");
        assertEquals(0xff0000,colourAt(flat,seam+64,32),"the interior keeps its actual material");
        int edge = colourAt(flat,seam,32), halfway = colourAt(flat,seam+32,32);
        assertTrue((edge&255) > (halfway&255) && (halfway&255)>0 && (edge&255)<127);

        for (int z=0;z<32;z++) for (int x=0;x<32;x++) tile.set(x,z,(x&1)==0?80:82,MATERIAL);
        state.acceptSection(SectionKey.of(0,sx,0),tile.toBytes());
        var uneven = mesh(true);
        assertEquals(82,vertex(uneven,seam,32));
        assertEquals(81.84375,vertex(uneven,seam+16,32));
        assertEquals(81.5,vertex(uneven,seam+32,32));
        assertEquals(81,vertex(uneven,seam+64,32));
    }

    @Test void theTransitionRejectsIncompleteOrReplacedFootprints() {
        var fine = new SurfaceSection();
        fine.set(30,0,80,0xffffff);
        fine.set(31,0,80,0x000000);
        fine.set(30,1,80,0xffffff);
        long key = SectionKey.of(0,-1,0);
        state.acceptSection(key,fine.toBytes());
        assertEquals(-1,state.readForMesh().areaColour(-1,0,1));
        fine.set(31,1,80,0x000000);
        state.acceptSection(key,fine.toBytes());
        assertEquals(0x7f7f7f,state.readForMesh().areaColour(-1,0,1));
        var replacement = new SurfaceSection();
        replacement.set(31,0,80,0x226633);
        state.acceptSection(SectionKey.of(1,-1,0),replacement.toBytes());
        assertEquals(-1,state.readForMesh().areaColour(-1,0,1));
    }

    private static int colourAt(PlanetSurfaceMesh mesh,int x,int z) {
        for (int i=0;i<mesh.quads;i++) {
            if (mesh.positions[12*i]==x && mesh.positions[12*i+2]==z) return mesh.colours[i]&0xffffff;
        }
        throw new AssertionError("missing face "+x+","+z);
    }

    @Test void flatWorldUsesTheConfiguredLayerAcrossTheSurveyBoundary() {
        var flat = com.terminaldetector.drmd.world.store.EarthRelief.flat(-60, MATERIAL);
        byte[] data = flat.encode();
        assertEquals(8, data.length);
        state.acceptRelief(com.terminaldetector.drmd.world.store.EarthRelief.decode(data));
        var tile = new SurfaceSection();
        tile.set(0, 0, -60, MATERIAL);
        state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
        assertEquals(-60, vertex(mesh(false), 16, 16));
        assertEquals(-60, state.readForMesh().height(-18000, 12000, 3));
        assertEquals(MATERIAL, state.readForMesh().colour(-18000, 12000, 3));
        tile.set(0, 0, -53, 0x778899);
        state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
        assertEquals(-53, state.readForMesh().height(0, 0, 0));
        assertEquals(0x778899, state.readForMesh().colour(0, 0, 0));
        data[0] = 0;
        assertThrows(IllegalArgumentException.class, () -> com.terminaldetector.drmd.world.store.EarthRelief.decode(data));
        state.apply(33, List.of(), List.of());
        assertEquals(SurfaceSection.NO_HEIGHT, state.readForMesh().height(0, 0, 0));
    }

    @Test void surveyedLowlandsAreNotLiftedToTheProceduralSeaLevel() {
        var tile = new SurfaceSection();
        for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++)
            tile.set(x, z, -12, MATERIAL, 3, 0L);
        state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
        assertEquals(-12.75, vertex(mesh(false), 16, 16));
    }

    @Test void newerFineDataWinsOnlyWithinItsFootprintUntilParentArrives() {
        var coarse = new SurfaceSection();
        coarse.set(31, 31, 145, 0x118833);
        coarse.set(15, 31, 162, 0x552255);
        long parent = SectionKey.of(1, -1, -1);
        state.acceptSection(parent, coarse.toBytes());
        var fine = new SurfaceSection();
        fine.set(31, 31, 77, MATERIAL, 2, 0x0100_0100_0100_0100L);
        long child = SectionKey.of(0, -1, -1);
        state.acceptSection(child, fine.toBytes());
        var projected = state.readForMesh();
        assertEquals(76.25, projected.height(-1, -1, 1));
        assertEquals(MATERIAL, projected.colour(-1, -1, 1));
        assertEquals(162, projected.height(-513, -1, 1));
        assertEquals(0x552255, projected.colour(-513, -1, 1));
        assertEquals(145, state.observedHeight(-1, -1, 1), "do not overwrite observations with a proxy");
        assertEquals(76.5 - 1.0 / 1024, projected.height(-1, -1, 5));
        // The L1 footprint covers an entire L6 cell, including the taller west neighbour.
        assertEquals(162, projected.height(-1, -1, 6));
        assertEquals(0x552255, projected.colour(-1, -1, 6));
        coarse.set(31, 31, 93, 0x002277);
        state.acceptSection(parent, coarse.toBytes());
        var revised = state.readForMesh();
        assertEquals(93, revised.height(-1, -1, 1));
        assertEquals(0x002277, revised.colour(-1, -1, 1));
        state.acceptSection(child, new SurfaceSection().toBytes());
        assertEquals(SurfaceSection.NO_HEIGHT, state.readForMesh().height(-1, -1, 1));
        state.apply(18, List.of(), List.of());
        assertEquals(SurfaceSection.NO_HEIGHT, state.readForMesh().height(-513, -1, 1));
    }

    @Test void oneFineTileCannotFillAnEntireLevelSixFootprint() {
        var fine = new SurfaceSection();
        fine.set(31, 31, 77, MATERIAL);
        state.acceptSection(SectionKey.of(0, -1, -1), fine.toBytes());
        var projected = state.readForMesh();
        assertEquals(77, projected.height(-1, -1, 5));
        assertEquals(SurfaceSection.NO_HEIGHT, projected.height(-1, -1, 6));
    }

    @Test void orbitalPeakFallsToSurvivingNeighbourBeforeParentPacketsArrive() {
        var survey = new SurfaceSection();
        survey.set(31, 0, 211, MATERIAL);
        survey.set(15, 0, 121, 0x258455, 3, 0L);
        state.acceptSection(SectionKey.of(1, -1, 0), survey.toBytes());
        var damage = new SurfaceSection();
        damage.set(31, 0, 73, 0x623126, 1, 0x0400_0400_0400_0400L);
        state.acceptSection(SectionKey.of(0, -1, 0), damage.toBytes());
        var during = state.readForMesh();
        assertEquals(120.25, during.height(-1, 0, 6), "the undamaged west hill now dominates");
        assertEquals(0x258455, during.colour(-1024, 1023, 6));
        assertEquals(211, state.observedHeight(-1, 0, 1), "the display projection is never a server observation");

        state.acceptSection(SectionKey.of(0, -2, 0), new SurfaceSection().toBytes());
        var cleared = state.readForMesh();
        assertEquals(72.75 - 1.0 / 1024, cleared.height(-1024, 1023, 6));
        assertEquals(1L << 16, cleared.relief(-1, 0, 6), "remaining cut belongs to the positive-X quadrant");
        assertEquals(0x623126, cleared.colour(-1, 0, 6));
        assertEquals(120.25, during.height(-1, 0, 6), "an in-flight build retains its snapshot");
        survey.set(31, 0, 163, 0x112233);
        state.acceptSection(SectionKey.of(1, -1, 0), survey.toBytes());
        assertEquals(163, state.readForMesh().height(-1, 0, 6), "later survey replaces the temporary projection");
    }

    @Test void aCompleteQuartetCanReplaceAnOrbitalPeakButThreeTilesCannot() {
        var orbital = new SurfaceSection();
        orbital.set(16, 31, 250, 0xaaaaaa);
        state.acceptSection(SectionKey.of(6, 0, -1), orbital.toBytes());
        for (int i = 0; i < 4; i++) {
            var quadrant = new SurfaceSection();
            quadrant.set(15, 15, 70+i, MATERIAL+i);
            state.acceptSection(SectionKey.of(0, 32+(i&1), -2+(i>>1)), quadrant.toBytes());
            var reader = state.readForMesh();
            assertEquals(i==3 ? 73 : 250, reader.height(16384, -1, 6));
            assertEquals(i==3 ? MATERIAL+3 : 0xaaaaaa, reader.colour(17407, -1024, 6));
        }
        assertEquals(250, state.observedHeight(16384, -1, 6));
    }

    @Test void movingTheTargetWithinAPatchUpdatesHudButDoesNotInvalidateTheMesh() {
        state.apply(17, List.of(), List.of(), List.of(0L));
        long earth = state.earthRevision();
        int horizon = state.observationRevision();
        state.apply(17, List.of(), List.of(), List.of(15L));
        assertEquals(15L, state.pendingImpacts().nearest(0, 0));
        assertEquals(horizon, state.observationRevision());
        assertEquals(earth, state.earthRevision());
        state.apply(17, List.of(), List.of(), List.of(15L, 2048L));
        assertEquals(horizon + 1, state.observationRevision());
        assertEquals(earth, state.earthRevision());
    }

    private static double vertex(PlanetSurfaceMesh mesh, int x, int z) {
        double h = Double.NaN;
        for (int i = 0; i < mesh.positions.length; i += 3) {
            if (mesh.positions[i] != x || mesh.positions[i + 2] != z) continue;
            double value = mesh.positions[i + 1] + EYE;
            if (Double.isFinite(h)) assertEquals(h, value, "shared vertex mismatch");
            h = value;
        }
        assertTrue(Double.isFinite(h), "vertex missing at " + x + "," + z);
        return h;
    }
}
