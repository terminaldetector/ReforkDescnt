package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.UUID;

/** Shared material frame of the paged station. Entity grids own all edits once materialized. */
final class OrbitalStationState {
    final OrbitalStationLaser laser = new OrbitalStationLaser();
    boolean started;
    AsteroidOrbitSystem.BeltStationFrame frame;
    private int welded, broken;

    static AsteroidOrbitRecord.Pose physicalFrame(BlockBodyEntity body, BlockPos offset) {
        Vec3d origin = body.localToWorld(Vec3d.of(offset).multiply(-1));
        var spin = body.physics().angularVelocity();
        return new AsteroidOrbitRecord.Pose(origin, body.rotation(), body.surfaceVelocityAt(origin), new Vec3d(spin.x(), spin.y(), spin.z()));
    }

    boolean sample(ServerWorld world, List<UUID> pages) {
        if (!started) return false;
        var before = frame;
        boolean found = false;
        for (int page = 0; page < pages.size(); page++) {
            // A severed upper module cannot drive the unopened parts of the lower station.
            if (page > 0 && (broken & (1 << (page - 1))) != 0) break;
            var body = BodySpatialIndex.find(world, pages.get(page)).orElse(null);
            if (body == null) continue;
            var pose = physicalFrame(body, page == 0 ? BlockPos.ORIGIN : OrbitalStationPage.offset(page));
            frame = new AsteroidOrbitSystem.BeltStationFrame(body.boardingMotionPaused() ? Long.MIN_VALUE : world.getTime(), pose);
            found = true;
            break;
        }
        if (!found && frame != null && frame.worldTick() != Long.MIN_VALUE) {
            frame = new AsteroidOrbitSystem.BeltStationFrame(Long.MIN_VALUE, frame.pose());
        }
        return !java.util.Objects.equals(before, frame);
    }

    /** Keep native constraints only for locally occupied interfaces. A broken material weld never reforms. */
    boolean updateWelds(ServerWorld world, UUID station, UUID engineering, List<UUID> pages) {
        if (!started) return false;
        var registry = BodyJointRegistry.get(world);
        int oldWelded = welded, oldBroken = broken;
        for (int page = 1; page < pages.size(); page++) {
            int bit = 1 << (page - 1);
            if ((broken & bit) != 0) continue;
            UUID id = OrbitalStationPage.weldId(station, page);
            UUID belowId = page == 1 ? engineering : pages.get(page - 1);
            var prior = registry.find(id).orElse(null);
            if ((welded & bit) != 0 && prior == null ||
                    prior != null && (!prior.a().body().equals(belowId) || !prior.b().body().equals(pages.get(page)))) {
                welded &= ~bit;
                broken |= bit;
                continue;
            }
            var lower = BodySpatialIndex.find(world, belowId).orElse(null);
            var upper = BodySpatialIndex.find(world, pages.get(page)).orElse(null);
            var socket = page == 1 ? OrbitalStationEngineering.TOP_SOCKET : OrbitalStationPage.roofSocket(page - 1);
            Vec3d joint = lower != null ? lower.localToWorld(Vec3d.ofCenter(socket)) :
                    upper != null ? upper.localToWorld(Vec3d.ofCenter(OrbitalStationPage.BOTTOM_SOCKET)) : null;
            boolean nearby = joint != null && world.getPlayers().stream().anyMatch(p -> p.isAlive() && !p.isSpectator() && p.squaredDistanceTo(joint) < 56 * 56);
            if (prior != null) {
                if (nearby) welded |= bit;
                else {
                    registry.remove(id);
                    welded &= ~bit;
                }
            } else if (nearby && lower != null && upper != null && OrbitalStationPage.dockingFacesMeet(lower, socket, upper)) {
                if (registry.links().size() >= BodyJointRegistry.MAX_JOINTS ||
                        registry.forBody(belowId).size() >= BodyJointRegistry.MAX_PER_BODY ||
                        registry.forBody(upper.getUuid()).size() >= BodyJointRegistry.MAX_PER_BODY) continue;
                OrbitalStationPage.weld(world, id, lower, socket, upper);
                welded |= bit;
            }
        }
        return welded != oldWelded || broken != oldBroken;
    }

    void write(NbtCompound tag) {
        if (laser.hasState()) tag.put("LaserCycle", laser.write());
        if (!started) return;
        var station = new NbtCompound();
        station.putInt("layout", 1);
        station.putInt("welded", welded);
        station.putInt("broken", broken);
        if (frame != null) {
            var p = frame.pose();
            put(station,"origin", p.centre()); put(station,"velocity", p.velocity()); put(station,"spin", p.angularVelocity());
            station.putDouble("qx",p.rotation().x()); station.putDouble("qy",p.rotation().y());
            station.putDouble("qz",p.rotation().z()); station.putDouble("qw",p.rotation().w());
        }
        tag.put("Station", station);
    }

    void read(NbtCompound outer) {
        var tag = outer.getCompound("Station");
        laser.read(outer.contains("LaserCycle") ? outer.getCompound("LaserCycle") : tag.getCompound("laser"));
        if (tag.getInt("layout") != 1) return;
        started = true;
        welded = tag.getInt("welded"); broken = tag.getInt("broken");
        if (tag.contains("originX") && tag.contains("qw")) {
            var q = new Quat(tag.getDouble("qx"),tag.getDouble("qy"),tag.getDouble("qz"),tag.getDouble("qw"));
            var pose = new AsteroidOrbitRecord.Pose(get(tag,"origin"), q, get(tag,"velocity"), get(tag,"spin"));
            frame = new AsteroidOrbitSystem.BeltStationFrame(Long.MIN_VALUE, pose); // Server time cannot replay absent physical ticks.
        }
    }

    private static Vec3d get(NbtCompound tag,String key) {
        return new Vec3d(tag.getDouble(key+"X"), tag.getDouble(key+"Y"), tag.getDouble(key+"Z"));
    }
    private static void put(NbtCompound tag,String key,Vec3d v) {
        tag.putDouble(key+"X",v.x); tag.putDouble(key+"Y",v.y); tag.putDouble(key+"Z",v.z);
    }
}
