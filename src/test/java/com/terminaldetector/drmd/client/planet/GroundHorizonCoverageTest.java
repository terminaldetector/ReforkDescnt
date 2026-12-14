package com.terminaldetector.drmd.client.planet;

import org.junit.jupiter.api.Test;
import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GroundHorizonCoverageTest {
    @Test
    void flightAcrossASectionBorderUsesOneContinuousMeasuredAltitude() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            var west = new SurfaceSection();
            var east = new SurfaceSection();
            west.set(31,0,65,0x556677,0,0x0100_0100_0100_0100L);
            east.set(0,0,96,0x556677);
            state.acceptSection(SectionKey.of(0,-1,0),west.toBytes());
            state.acceptSection(SectionKey.of(0,0,0),east.toBytes());
            assertEquals(64,state.eyeGround(-8,8,1,true));
            assertEquals(96,state.eyeGround(8,8,1,true));
            assertEquals(80,state.eyeGround(0,8,1,true));
            assertEquals(.004,state.eyeGround(.001,8,1,true)-state.eyeGround(-.001,8,1,true),1e-8);
        } finally { state.clear(); }
    }

    @Test
    void aDistantMaximumCannotPunchAHoleInTheOrbitalFootprint() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.acceptRelief(EarthRelief.flat(-60,0x445566));
            var distant = new SurfaceSection();
            distant.set(0,0,1500,0x222222);
            state.acceptSection(SectionKey.of(6,0,0),distant.toBytes());
            double ground = state.eyeGround(8,8,1,true);
            assertEquals(-60,ground);
            assertEquals(128,HorizonProjection.innerRadius(128,512,80-ground));
            assertEquals(0,HorizonProjection.innerRadius(128,512,1501-ground));
            assertEquals(SurfaceSection.NO_HEIGHT,state.observedHeight(8,8,0));
        } finally { state.clear(); }
    }

    @Test
    void loadedFootprintKeepsBackdropAtTheNativeDrawHandoff() {
        double drop = 174.80839390839716 - 69;
        assertEquals(.23713378, GroundHorizonCoverage.bridgeOpacity(0, drop, 1), 1e-6);
    }

    @Test
    void depthOverlapStartsSmoothlyAndKeepsTheMissingTerrainFallback() {
        assertEquals(0, GroundHorizonCoverage.bridgeOpacity(0, 16, 1));
        assertEquals(0, GroundHorizonCoverage.bridgeOpacity(0, 16.001, 1), 1e-8);
        assertEquals(.12, GroundHorizonCoverage.bridgeOpacity(0, 64, 1), 1e-6);
        assertEquals(.34, GroundHorizonCoverage.bridgeOpacity(0, 64, 0), 1e-6);
        assertEquals(.24, GroundHorizonCoverage.bridgeOpacity(0, 112, 1), 1e-6);
        assertEquals(.46, GroundHorizonCoverage.bridgeOpacity(0, 112, .5), 1e-6);
        assertEquals(.68, GroundHorizonCoverage.bridgeOpacity(0, 112, 0), 1e-6);
    }

    @Test
    void existingAltitudeOpacityRetainsAuthority() {
        assertEquals(1, GroundHorizonCoverage.bridgeOpacity(1, 112, 1));
        assertEquals(.62, GroundHorizonCoverage.bridgeOpacity(.5f, 112, 1), 1e-6);
        assertEquals(.5, GroundHorizonCoverage.bridgeOpacity(.5f, 8, 1), 1e-6);
    }
}
