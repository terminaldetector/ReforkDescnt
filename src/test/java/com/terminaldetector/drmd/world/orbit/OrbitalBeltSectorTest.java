package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrbitalBeltSectorTest {
    @Test
    void fourDistinctBoardingTracksKeepTheirSeededIdentityAndRemainBelowTheMoon() {
        var ids = new HashSet<UUID>();
        for (var sector : OrbitalBeltSector.values()) {
            var record = sector.initial(-17381);
            assertTrue(ids.add(record.id()));
            assertNotEquals(record.id(), sector.initial(-17382).id());
            assertEquals(record, AsteroidOrbitRecord.read(record.write(new NbtCompound())));
            assertThrows(IllegalStateException.class, () -> sector.poseAt(record.withPhase(AsteroidOrbitRecord.Phase.PHYSICAL), 99));
            for (long tick = 0; tick < OrbitalBeltSector.CYCLE_TICKS; tick += 1000) {
                var pose = sector.poseAt(record, tick);
                assertTrue(pose.centre().y > 3300 + OrbitalBeltSector.ADMISSION_REACH);
                assertTrue(pose.centre().y < ContinuumAltitudeProfile.MOON_BASE_Y - OrbitalBeltSector.ADMISSION_REACH);
                assertEquals(pose, sector.poseAt(record, tick + OrbitalBeltSector.CYCLE_TICKS));
                Vec3d derivative = sector.poseAt(record, tick + 1).centre().subtract(sector.poseAt(record, tick - 1).centre()).multiply(10);
                assertTrue(derivative.distanceTo(pose.velocity()) < 1e-6);
            }
        }
        assertEquals(4, ids.size());
        for (long tick : new long[]{0, 1000, 53_423, -43}) {
            var nodes = new ArrayList<Vec3d>();
            for (var sector : OrbitalBeltSector.values()) {
                Vec3d node = sector.poseAt(sector.initial(-17381), tick).centre();
                assertTrue(nodes.stream().allMatch(other -> other.distanceTo(node) > 2000));
                nodes.add(node);
            }
        }
    }
}
