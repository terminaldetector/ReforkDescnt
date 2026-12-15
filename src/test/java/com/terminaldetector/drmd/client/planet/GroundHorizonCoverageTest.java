package com.terminaldetector.drmd.client.planet;

import org.junit.jupiter.api.Test;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroundHorizonCoverageTest {
    @Test
    void cameraAndWorkerKeepTheCurvedDatumWhenTheLocalSurveyEnds() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            for (var scale : PlanetScale.values()) {
                var worker = new MeshSurfaceReader(key -> null,null,null,scale);
                for (int x : new int[]{-8200,-8184,8184,8200}) {
                    double sea = scale.earthRadius()-1;
                    double expected = scale.earthCenterY()+Math.sqrt(sea*sea-(double)x*x-64);
                    assertEquals(expected,state.eyeGround(x,8,1,true,scale),1e-8);
                    assertEquals(expected,worker.eyeGround(x,8,1,true),1e-8);
                    assertEquals(SurfaceSection.NO_HEIGHT,worker.height(x,8,0));
                    assertTrue(Double.isNaN(state.surfaceForCoverage(x,8,1,true)));
                }
            }
        } finally { state.clear(); }
    }

    @Test
    void opacityUsesRadialHeightAtEveryLatitudeAndAbsoluteHeightOnAFlatWorld() {
        assertEquals(-63,HorizonExtent.atmosphereY(null,900,-63,100));
        for (var scale : PlanetScale.values()) {
            int radius = scale.earthRadius()+768;
            double centre = scale.earthCenterY();
            double reference = ContinuumAltitudeProfile.EARTH_REFERENCE_Y+768;
            assertEquals(reference,HorizonExtent.atmosphereY(scale,0,centre+radius,0));
            assertEquals(reference,HorizonExtent.atmosphereY(scale,0,centre-radius,0));
            assertEquals(.5f,HorizonExtent.airglow(HorizonExtent.atmosphereY(scale,radius,centre,0)));
        }
    }

    @Test
    void coverageChecksTheSolidSectionAtPositiveAndNegativeTopFaces() {
        assertEquals(63,GroundHorizonCoverage.surfaceBlockY(64));
        assertEquals(-65,GroundHorizonCoverage.surfaceBlockY(-64));
        assertEquals(-64,GroundHorizonCoverage.surfaceBlockY(-63.75));
        assertEquals(64,GroundHorizonCoverage.surfaceBlockY(64.25));
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.acceptRelief(EarthRelief.flat(-60,0x445566));
            assertEquals(-60,state.surfaceForCoverage(0,0,10,true));
            assertEquals(-60,state.surfaceForCoverage(0,0,10,false));
        } finally { state.clear(); }
    }

    @Test
    void projectionAndCoverageTaperTogetherAtAnyRenderDistance() {
        for (int chunks : new int[]{2,12,32}) {
            double view = chunks*16, clip = view*4;
            assertEquals(view,HorizonProjection.innerRadius(view,clip,.72*clip));
            assertEquals(view*.5,HorizonProjection.innerRadius(view,clip,.84*clip),1e-9);
            assertEquals(0,HorizonProjection.innerRadius(view,clip,.96*clip),1e-9);
            assertEquals(0,HorizonProjection.innerRadius(view,clip,clip+1));
            assertEquals(0,HorizonProjection.innerRadius(view,clip,Double.NaN));
            for (var join : new double[]{.72*clip,.96*clip}) {
                assertEquals(HorizonProjection.innerRadius(view,clip,join-.001),
                        HorizonProjection.innerRadius(view,clip,join+.001),1e-6);
            }
        }
    }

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
