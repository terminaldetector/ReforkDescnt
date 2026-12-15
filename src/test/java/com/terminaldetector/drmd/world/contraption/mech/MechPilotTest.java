package com.terminaldetector.drmd.world.contraption.mech;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MechPilotTest {
    @Test void escortKeepsClearOfOwnerAndBrakesWithoutCrossingStandOff() {
        assertEquals(0, MechPilot.approach(new Vec3(0,0,0),14).length());
        assertEquals(0, MechPilot.approach(new Vec3(0,-14,0),14).length());
        assertEquals(new Vec3(0,.75,0), MechPilot.approach(new Vec3(0,15,0),14));
        var direction=new Vec3(-65,87,11);
        var desired=MechPilot.approach(direction,14);
        assertEquals(4.5,desired.length(),1e-10);
        assertEquals(1,direction.normalized().dot(desired.normalized()),1e-10);
    }

    @Test void stationKeepingRejectsSmallRotorVibrationButCorrectsDrift() {
        assertEquals(0,MechPilot.approach(new Vec3(.04,.04,.04),0).length());
        assertEquals(new Vec3(1.5,0,-1.5),MechPilot.approach(new Vec3(2,0,-2),0));
    }
}
