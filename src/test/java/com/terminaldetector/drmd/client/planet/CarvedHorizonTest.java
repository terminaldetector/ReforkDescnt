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
