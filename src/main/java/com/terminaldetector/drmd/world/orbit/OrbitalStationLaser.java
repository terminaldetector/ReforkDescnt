package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.network.TerrainImpactSync;
import com.terminaldetector.drmd.world.compat.CubicTerrainEdits;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyControlCore;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingPose;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponEmitter;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.event.TerrainImpactRecord;
import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import org.joml.Vector3f;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** One firing window per world-time cycle. A pristine catalogue grid transfers authority to its physical machinery on approach. */
final class OrbitalStationLaser {
    static final BlockPos EMITTER = new BlockPos(0, 0, -1), CORE = new BlockPos(0, 1, 0);
    static final int CYCLE = 600, CHARGE = 20, FIRE = 60;
    private static final double MAX_RANGE = 6_144;
    private static final DustParticleEffect CHARGING = new DustParticleEffect(new Vector3f(.15f,.85f,1f), .8f);
    private static final DustParticleEffect FIRING = new DustParticleEffect(new Vector3f(.82f,.29f,1f), 1.4f);
    private enum Phase { READY, AIM, CHARGING, COOLING }
    private Phase phase = Phase.READY;
    private long cycle = -1;
    private UUID target;
    private Vec3d lock;
    private AsteroidOrbitSystem.BeltStrike strike;
    private String result = "NONE";

    String status(long tick) {
        return (Math.floorDiv(tick, CYCLE) == cycle ? phase.name() : "READY") + " last=" + result;
    }

    Optional<AsteroidOrbitSystem.BeltStrike> visibleStrike(long tick) {
        return strike != null && tick >= strike.firedAt() && tick - strike.firedAt() < 20 ? Optional.of(strike) : Optional.empty();
    }

    boolean hasState() { return cycle >= 0; }

    private record Source(UUID id, BlockBodyEntity dock, Vec3d muzzle, Vec3d axis) {
        static Source pristine(UUID id, AsteroidOrbitRecord.Pose pose) {
            var axis = pose.rotation().rotate(new com.terminaldetector.drmd.client.portal.PortalTransform.Vec3(0, -1, 0));
            var slot = BoardingSystem.pure(Vec3d.ofCenter(EMITTER).add(0, -.65, 0));
            var local = pose.rotation().rotate(slot);
            return new Source(id, null, pose.centre().add(local.x(), local.y(), local.z()), new Vec3d(axis.x(), axis.y(), axis.z()));
        }
    }

    boolean tick(ServerWorld world,UUID dockId,UUID sectionId,long now,Supplier<AsteroidOrbitRecord.Pose> pristine){
        return tick(world,dockId,sectionId,now,true,pristine);
    }

    boolean tick(ServerWorld world, UUID dockId, UUID sectionId, long now, boolean gridOnline, Supplier<AsteroidOrbitRecord.Pose> pristine) {
        long window = Math.floorDiv(now, CYCLE);
        int elapsed = Math.floorMod(now, CYCLE);
        boolean active = phase == Phase.AIM || phase == Phase.CHARGING;
        if (!active && (cycle == window || elapsed >= 5)) return false;
        var dock = BodySpatialIndex.find(world, dockId).orElse(null);
        Source source = null;
        if (gridOnline && world.getDifficulty() != Difficulty.PEACEFUL) {
            if (dock != null) {
                var section = BodySpatialIndex.find(world, sectionId).orElse(null);
                if (enabled(world, dock, section)) source = new Source(dockId, dock, MountedWeaponEmitter.muzzle(dock, EMITTER),
                        MountedWeaponEmitter.direction(dock, EMITTER));
            } else if (pristine != null) {
                // A PHYSICAL or DESTROYED dock can never fall back to an intact catalogue grid.
                source = Source.pristine(dockId, pristine.get());
            }
        }
        return advance(world, now, source, active, window, elapsed);
    }

    /** A fixed station uses the same charge, target lock, cover and loaded-cube trace as the moving docks. */
    boolean tickFixed(ServerWorld world, UUID id, long now, Vec3d muzzle, Vec3d axis,
                      java.util.function.BooleanSupplier connected) {
        long window = Math.floorDiv(now, CYCLE);
        int elapsed = Math.floorMod(now, CYCLE);
        boolean active = phase == Phase.AIM || phase == Phase.CHARGING;
        if (!active && (cycle == window || elapsed >= 5)) return false;
        Source source = world.getDifficulty()!=Difficulty.PEACEFUL && connected.getAsBoolean()
                ? new Source(id, null, muzzle, axis) : null;
        return advance(world, now, source, active, window, elapsed);
    }

    private boolean advance(ServerWorld world, long now, Source source, boolean active, long window, int elapsed) {
        if (!active) {
            if (source == null) return false;
            var muzzle = source.muzzle();
            var axis = source.axis();
            var player = world.getPlayers().stream().filter(OrbitalStationLaser::eligible)
                    .filter(p -> withinArc(muzzle, axis, p.getBoundingBox().getCenter()))
                    .min(Comparator.comparingDouble(p -> p.squaredDistanceTo(muzzle))).orElse(null);
            if (player == null) return false;
            cycle = window;
            phase = Phase.AIM;
            target = player.getUuid();
            lock = player.getBoundingBox().getCenter();
            warn(player, "aim");
            return true;
        }

        var player = world.getPlayerByUuid(target) instanceof ServerPlayerEntity p ? p : null;
        if (window != cycle || elapsed >= FIRE + 5 || !eligible(player) || source == null) {
            return cancel(player);
        }
        var muzzle = source.muzzle();
        var axis = source.axis();
        if (phase == Phase.AIM) {
            if (elapsed < CHARGE) return false;
            if (elapsed >= CHARGE + 5) return cancel(player);
            // Lock once. Leaving the marked position or placing cover after this warning works.
            lock = player.getBoundingBox().getCenter();
            if (!withinArc(muzzle, axis, lock)) return cancel(player);
            phase = Phase.CHARGING;
            warn(player, "charge");
            pulse(world, lock, CHARGING);
            pulse(world, muzzle, CHARGING);
            return true;
        }
        if (elapsed < FIRE) return false;
        if (!withinArc(muzzle, axis, lock)) return cancel(player);
        phase = Phase.COOLING;
        var shot = trace(world, source, player, lock);
        result = shot.result();
        strike = new AsteroidOrbitSystem.BeltStrike(cycle, now, muzzle, shot.end());
        line(world, muzzle, shot.end());
        target = null;
        lock = null;
        return true;
    }

    private boolean cancel(ServerPlayerEntity player) {
        if (player != null && player.isAlive()) warn(player, "cancel");
        target = null;
        lock = null;
        phase = Phase.COOLING;
        return true;
    }

    private static void warn(ServerPlayerEntity player, String state) {
        player.sendMessage(Text.translatable("message.drmd.orbital_laser." + state), true);
    }

    private static boolean eligible(ServerPlayerEntity player) {
        return player != null && player.isAlive() && !player.isRemoved() && !player.isCreative() && !player.isSpectator()
                && !player.getAbilities().invulnerable && player.interactionManager.getGameMode() == GameMode.SURVIVAL;
    }

    private static boolean enabled(ServerWorld world, BlockBodyEntity dock, BlockBodyEntity section) {
        return section != null && !dock.controlCore().bound() && intact(dock)
                && OrbitalStationEngineering.powered(section) && welded(world, dock.getUuid(), section.getUuid());
    }

    static boolean intact(BlockBodyEntity dock) {
        return BodyControlCore.isCore(dock.getLocalBlock(CORE))
                && dock.getLocalBlock(EMITTER).isOf(ModWorldBlocks.SHIP_LASER);
    }

    static boolean welded(ServerWorld world, UUID dock, UUID section) {
        return BodyJointRegistry.get(world).find(OrbitalStationEngineering.weldId(dock)).filter(w ->
                w.a().body().equals(dock) && w.b().body().equals(section)).isPresent();
    }

    private static boolean withinArc(Vec3d origin, Vec3d axis, Vec3d point) {
        var delta = point.subtract(origin);
        double length = delta.length();
        return length >= 2 && length <= MAX_RANGE && delta.dotProduct(axis) >= .9 * length;
    }

    private record Shot(Vec3d end, String result) {}

    /** A missing cube ends the confirmed trace. No reads, contacts or terrain effects beyond it. */
    private static Shot trace(ServerWorld world, Source source, ServerPlayerEntity player, Vec3d lock) {
        var origin = source.muzzle();
        var delta = lock.subtract(origin);
        var direction = delta.normalize();
        double range = Math.min(MAX_RANGE, delta.length() + 16);
        var start = origin;
        var path = new StationLaserPath(world);
        for (double offset = 0; offset < range; offset += 128) {
            var next = origin.add(direction.multiply(Math.min(range, offset + 128)));
            var segment = path.segment(start, next);
            var terrain = segment.terrain();
            var closest = segment.end();
            if (segment.clipped() && start.squaredDistanceTo(closest) < 1e-10) return new Shot(start, "UNOBSERVED");
            var area = new Box(start, closest).expand(.01);
            BlockBodyEntity hull = null;
            LivingEntity actor = null;
            for (var body : BodySpatialIndex.query(world, area)) {
                var hit = body.physicsRaycast(start, closest);
                if (hit.isPresent() && hit.get().squaredDistanceTo(start) < closest.squaredDistanceTo(start)) {
                    closest = hit.get();
                    hull = body;
                }
            }
            for (var entity : world.getEntitiesByClass(LivingEntity.class, area,
                    e -> e.isAlive() && !e.isSpectator())) {
                var hit = actorHit(entity, start, closest);
                if (hit.isPresent() && hit.get().squaredDistanceTo(start) < closest.squaredDistanceTo(start)) {
                    closest = hit.get();
                    actor = entity;
                }
            }
            if (actor != null) {
                var dock = source.dock();
                var damage = dock == null ? world.getDamageSources().magic() : world.getDamageSources().indirectMagic(dock, dock);
                boolean damaged = !(actor instanceof ServerPlayerEntity p && !eligible(p)) && actor.damage(damage, 12f);
                return new Shot(closest, damaged ? "ENTITY_HIT" : "ENTITY_SHIELDED");
            }
            if (hull != null) {
                var at = BlockPos.ofFloored(closest);
                if (WorldEditSafety.permitsNaturalDebris(world, at) && WorldEditSafety.mayChange(world, at, player)) {
                    hull.weaponHit(closest, direction, 24f);
                }
                return new Shot(closest, "HULL_CONTACT");
            }
            if (terrain != null) {
                var pos = terrain.getBlockPos();
                if (WorldEditSafety.permitsNaturalDebris(world, pos) && WorldEditSafety.mayChange(world, pos, player)
                        && BlockDamage.carveSurfaceStroke(world, pos, closest, closest.add(direction.multiply(.32)), 24)) {
                    long revision = source.dock() == null ? 0 : source.dock().shapeRevision();
                    WorldEventState.get(world).recordImpact(world.getTime(), source.id(), source.id(),
                            revision, List.of(pos), TerrainImpactRecord.Kind.STATION);
                    CubicTerrainEdits.changed(world, D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ()));
                    TerrainImpactSync.changed(world);
                    return new Shot(closest, "TERRAIN_CHANGED");
                }
                return new Shot(closest, "TERRAIN_CONTACT");
            }
            if (segment.clipped()) return new Shot(closest, "UNOBSERVED");
            start = next;
        }
        return new Shot(start, "CLEAR");
    }

    private static Optional<Vec3d> actorHit(LivingEntity entity, Vec3d start, Vec3d end) {
        if (entity instanceof ServerPlayerEntity player && BoardingPose.active(player)) {
            var inv = BoardingPose.frame(player).inverse();
            var a = inv.rotate(BoardingSystem.pure(start.subtract(player.getPos())));
            var b = inv.rotate(BoardingSystem.pure(end.subtract(player.getPos())));
            double half = player.getWidth() * .5;
            var local = new Box(-half, 0, -half, half, player.getHeight(), half);
            var from = new Vec3d(a.x(), a.y(), a.z());
            var to = new Vec3d(b.x(), b.y(), b.z());
            if (local.contains(from)) return Optional.of(start);
            return local.raycast(from, to).map(point -> start.lerp(end, point.distanceTo(from) / from.distanceTo(to)));
        }
        var box = entity.getBoundingBox();
        return box.contains(start) ? Optional.of(start) : box.raycast(start, end);
    }

    private static void pulse(ServerWorld world, Vec3d point, DustParticleEffect dust) {
        world.spawnParticles(dust, point.x, point.y, point.z, 3, .11, .11, .11, .01);
    }

    private static void line(ServerWorld world, Vec3d from, Vec3d to) {
        if (from.squaredDistanceTo(to) < .0001) return;
        int n = (int) Math.min(20, Math.ceil(from.distanceTo(to)));
        for (int i = 0; i <= n; i++) {
            var p = from.lerp(to, i / (double)n);
            world.spawnParticles(FIRING, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    NbtCompound write() {
        var tag = new NbtCompound();
        tag.putLong("cycle", cycle);
        tag.putString("phase", phase.name());
        if (target != null) { tag.putUuid("target", target); put(tag, "lock", lock); }
        if (strike != null) {
            tag.putLong("shotCycle", strike.cycle()); tag.putLong("firedAt", strike.firedAt());
            put(tag, "origin", strike.origin()); put(tag, "end", strike.end());
            tag.putString("result", result);
        }
        return tag;
    }

    void read(NbtCompound tag) {
        target = null;
        lock = null;
        strike = null;
        result = "NONE";
        phase = Phase.READY;
        cycle = -1;
        if (!tag.contains("cycle")) return;
        cycle = tag.getLong("cycle");
        try { phase = Phase.valueOf(tag.getString("phase")); } catch (IllegalArgumentException ex) { phase = Phase.COOLING; }
        if (tag.containsUuid("target")) { target = tag.getUuid("target"); lock = get(tag, "lock"); }
        if ((phase == Phase.AIM || phase == Phase.CHARGING) && (target == null || lock == null)) phase = Phase.COOLING;
        if (tag.contains("firedAt")) {
            var origin = get(tag, "origin");
            var end = get(tag, "end");
            if (origin != null && end != null && origin.squaredDistanceTo(end) <= MAX_RANGE * MAX_RANGE + 1) {
                strike = new AsteroidOrbitSystem.BeltStrike(tag.getLong("shotCycle"), tag.getLong("firedAt"), origin, end);
                result = tag.getString("result");
            }
        }
    }

    private static void put(NbtCompound tag, String key, Vec3d v) {
        tag.putDouble(key + "X", v.x); tag.putDouble(key + "Y", v.y); tag.putDouble(key + "Z", v.z);
    }
    private static Vec3d get(NbtCompound tag, String key) {
        if (!tag.contains(key + "X") || !tag.contains(key + "Y") || !tag.contains(key + "Z")) return null;
        var v = new Vec3d(tag.getDouble(key + "X"), tag.getDouble(key + "Y"), tag.getDouble(key + "Z"));
        return Double.isFinite(v.lengthSquared()) ? v : null;
    }
}
