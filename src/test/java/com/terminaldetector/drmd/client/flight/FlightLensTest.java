package com.terminaldetector.drmd.client.flight;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightLensTest {
    @Test void alternatingFrameLengthsPreserveOrientationAndAStationaryPortalExit() {
        for (boolean assisted : new boolean[]{true,false}) {
            var whole = new FlightLens();
            var split = new FlightLens();
            for (int step=0;step<60;step++) {
                int rate = step<15 ? 120 : step<28 ? -90 : 0;
                double angle = whole.angle(rate*.05,.05,assisted);
                double dt = step%2==0 ? .008 : .042;
                assertEquals(angle,split.angle(rate*dt,dt,assisted)
                        +split.angle(rate*(.05-dt),.05-dt,assisted),1e-10);
            }
            split.angle(11,.05,assisted);
            split.clear();
            assertEquals(0,split.angle(0,.05,assisted));
        }
        double blend=FlightLens.rollBlend(.025);
        assertEquals(FlightLens.rollAngle(0,175,.05,FlightLens.rollBlend(.05)),
                FlightLens.rollAngle(0,175,.025,blend)+FlightLens.rollAngle(175*blend,175,.025,blend),1e-10);
    }
}
