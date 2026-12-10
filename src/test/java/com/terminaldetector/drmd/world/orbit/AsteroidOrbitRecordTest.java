package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsteroidOrbitRecordTest {
    @Test
    void thePhysicalHandoffGetsTheVelocityOfTheAnalyticPathAndSurfaceSpin() {
        var record = AsteroidOrbitRecord.initial(714, 100);
        var middle = record.poseAt(500);
        var before = record.poseAt(499);
        var after = record.poseAt(501);
        assertEquals(4096, middle.centre().y);
        var radial = middle.centre().subtract(AsteroidOrbitRecord.ORBIT_CENTRE);
        assertEquals(AsteroidOrbitRecord.TRACK_RADIUS, radial.length(), 1e-10);
        assertEquals(0, radial.dotProduct(middle.velocity()), 1e-10);
        assertTrue(middle.velocity().length() > 1);
        assertTrue(after.centre().subtract(before.centre()).multiply(10).distanceTo(middle.velocity()) < 1e-5);

        var feature = new Vec3(3, 1, 2);
        var worldFeature = middle.rotation().rotate(feature);
        var measuredSpin = after.rotation().rotate(feature).minus(before.rotation().rotate(feature)).scaled(10);
        var spin = middle.angularVelocity().crossProduct(new Vec3d(worldFeature.x(), worldFeature.y(), worldFeature.z()));
        assertTrue(spin.length() > .5);
        assertTrue(spin.distanceTo(new Vec3d(measuredSpin.x(), measuredSpin.y(), measuredSpin.z())) < 1e-4);
    }

    @Test
    void savedIdentityAndEpochSurviveReloadAndOnlyTheOrbitalPhaseProducesAnAnalyticPose() {
        var initial = AsteroidOrbitRecord.initial(-77381, 1000);
        assertEquals(initial.id(), AsteroidOrbitRecord.initial(-77381, 2000).id());
        assertNotEquals(initial.id(), AsteroidOrbitRecord.initial(-77382, 1000).id());
        var originalPose = initial.poseAt(1420);
        for (var phase : AsteroidOrbitRecord.Phase.values()) {
            var saved = initial.withPhase(phase);
            var read = AsteroidOrbitRecord.read(saved.write(new NbtCompound()));
            assertEquals(saved, read);
            if (phase == AsteroidOrbitRecord.Phase.ORBITING) assertEquals(originalPose, read.poseAt(1420));
            else assertThrows(IllegalStateException.class, () -> read.poseAt(1420));
        }
    }
}
