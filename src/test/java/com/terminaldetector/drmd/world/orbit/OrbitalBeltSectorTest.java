package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.BabelComplex;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrbitalBeltSectorTest {
    @Test
    void bothPolarSitesHaveExactTransitWindowsIncludingCycleWrap() {
        var dock=OrbitalBeltSector.LASER_DOCK;
        for(var scale:PlanetScale.values())for(int seed=0;seed<=1;seed++) {
            var site=BabelComplex.site(scale,seed);
            int offset=site.x()>0?3:OrbitalBeltSector.CYCLE_TICKS/2+3;
            long now=OrbitalBeltSector.CYCLE_TICKS;
            var pass=BabelPass.window(site,offset,now);
            assertEquals(-3,pass.centre());
            assertEquals(site.x(),pass.crossing().centre().x,1e-8);
            assertEquals(site.z(),pass.crossing().centre().z,1e-8);
            assertEquals(site.x()>0,pass.crossing().velocity().y>0);
            assertTrue(BabelPass.overhead(site,dock.poseAt(offset,now+pass.enter()).centre()));
            assertTrue(BabelPass.overhead(site,dock.poseAt(offset,now+pass.leave()).centre()));
            assertFalse(BabelPass.overhead(site,dock.poseAt(offset,now+pass.enter()-1).centre()));
            assertFalse(BabelPass.overhead(site,dock.poseAt(offset,now+pass.leave()+1).centre()));
            assertTrue(BabelPass.window(site,offset,now+pass.leave()+1).enter()>0);
        }
    }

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
