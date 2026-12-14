package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-owned progression of one lunar emitter. A reload or portal passage requires a fresh warning. */
public final class LunarDronePattern {
    public static final int MAX_LIVE_ROUNDS = 32, MAX_SHOTS_PER_TICK = 3;
    private static final String ROUND_TAG = "drmd.lunar.patrol_round";
    private static final int WARN_TICKS = 12, REST_TICKS = 26;
    private static final Map<ServerWorld, Budget> BUDGETS = new WeakHashMap<>();

    private record Lane(UUID target, long firstShot, long expires) {}
    private static final class Budget {
        final Map<UUID,Lane> lanes = new HashMap<>();
        final Set<UUID> rounds = new HashSet<>();
        long tick = Long.MIN_VALUE;
        int shots, reserved;
        Lane warn(UUID shooter, UUID target, long now, long duration) {
            lanes.values().removeIf(lane -> lane.expires <= now);
            if (lanes.size() >= 6) return null;
            Lane partner = null;
            for (Lane lane : lanes.values()) {
                if (!lane.target.equals(target)) continue;
                if (partner != null) return null;
                partner = lane;
            }
            long firstShot = now + WARN_TICKS;
            if (partner != null) firstShot = Math.max(firstShot, partner.firstShot + 8);
            var lane = new Lane(target, firstShot, firstShot + duration);
            lanes.put(shooter,lane);
            return lane;
        }
    }

    private enum Shape {
        PETALS(3), SPIRAL(4), BROKEN_RING(5), SINGLE(1);
        final int rounds;
        Shape(int rounds) { this.rounds = rounds; }
    }

    private final Shape districtShape;
    private Shape shape;
    private Vec3d axis, side, up;
    private UUID targetId;
    private long ready, expires, restUntil, nextSightCheck, portalRevision;
    private int shotIndex;

    public LunarDronePattern(ArchonMoon.Layer layer) {
        districtShape = switch (layer) {
            case RESEARCH, INDUSTRY -> Shape.SPIRAL;
            case SHIELD, REACTOR -> Shape.BROKEN_RING;
            default -> Shape.PETALS;
        };
    }

    public static void onLoad(ServerWorld world, Entity entity) {
        if (entity instanceof ProjectileEntity && entity.getCommandTags().contains(ROUND_TAG)) {
            budget(world).rounds.add(entity.getUuid());
        }
    }

    public static void onUnload(ServerWorld world, Entity entity) {
        var b = BUDGETS.get(world);
        if (b != null) {
            if (entity instanceof ProjectileEntity) b.rounds.remove(entity.getUuid());
            if (entity instanceof DroneEntity) b.lanes.remove(entity.getUuid());
        }
    }

    public static void forget(ServerWorld world) { BUDGETS.remove(world); }
    private static Budget budget(ServerWorld world) { return BUDGETS.computeIfAbsent(world, w -> new Budget()); }

    public boolean withdrawing(long now) { return now < restUntil; }
    public boolean holding(long now) { return targetId != null && now < expires; }

    /** Called after the normal weapon owner/target, smoke, energy and muzzle checks. */
    public Vec3d aim(ServerWorld world, DroneEntity drone, LivingEntity target, Vec3d muzzle, Vec3d direct) {
        long now = world.getTime();
        var pool = budget(world);
        if (targetId != null && (!targetId.equals(target.getUuid()) || now >= expires || drone.portalFrameRevision() != portalRevision)) {
            finish(pool,drone,now);
        }
        if (withdrawing(now)) return null;
        if (targetId == null) {
            if (now < nextSightCheck) return null;
            nextSightCheck = now + 6;
            var weapon = drone.weaponRole();
            shape = weapon.weaponHoming || weapon.weaponSplash > 0 ? Shape.SINGLE : districtShape;
            long duration = (long)Math.ceil(weapon.weaponCooldown * 20 + 4) * shape.rounds + 16;
            var lane = pool.warn(drone.getUuid(),target.getUuid(),now,duration);
            if (lane == null) return null;
            Vec3d targetPos = target.getBoundingBox().getCenter();
            if (!WorldEditSafety.loadedSegment(world,muzzle,targetPos) || !drone.canSee(target)) {
                pool.lanes.remove(drone.getUuid());
                return null;
            }
            targetId = target.getUuid();
            axis = direct.normalize();
            // Keep the frame fixed in the world for the whole attack, including vertical shaft shots.
            side = axis.crossProduct(Math.abs(axis.y) < .9 ? new Vec3d(0,1,0) : new Vec3d(1,0,0)).normalize();
            up = axis.crossProduct(side);
            shotIndex = 0;
            ready = lane.firstShot;
            expires = lane.expires;
            portalRevision = drone.portalFrameRevision();
            world.playSound(null,muzzle.x,muzzle.y,muzzle.z,SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME,SoundCategory.HOSTILE,.8f,shape == Shape.SINGLE ? .7f : 1.25f);
            // Show the openings on the emitter side of the arena using the same directions as the rounds.
            for (int i=0;i<shape.rounds;i++) {
                Vec3d mark = muzzle.add(direction(i).multiply(5));
                world.spawnParticles(ParticleTypes.END_ROD,mark.x,mark.y,mark.z,1,0,0,0,0);
            }
            return null;
        }
        return now >= ready ? direction(shotIndex) : null;
    }

    private Vec3d direction(int index) {
        if (shape == Shape.SINGLE) return axis;
        double angle = switch (shape) {
            case PETALS -> index * 2 * Math.PI / 3;
            case SPIRAL -> index * Math.PI * .83;
            case BROKEN_RING -> (index + 1) * Math.PI / 3; // Keep one sector empty.
            case SINGLE -> 0;
        };
        double spread = shape == Shape.SPIRAL ? .09 + .055 * index : .22;
        return axis.add(side.multiply(spread*Math.cos(angle))).add(up.multiply(spread*Math.sin(angle))).normalize();
    }

    /** Called inside the drone's existing energy transaction on its authoritative thread. */
    public boolean emit(ServerWorld world, DroneEntity drone, WeaponCore.FireConfig cfg) {
        var pool = budget(world);
        long now = world.getTime();
        if (pool.tick != now) { pool.tick=now; pool.shots=0; }
        if (pool.shots + pool.reserved >= MAX_SHOTS_PER_TICK) return false;
        if (pool.rounds.size() + pool.reserved >= MAX_LIVE_ROUNDS) {
            // A later Forge listener can cancel a provisional join. Only the
            // authoritative entity index can confirm a live, tagged round.
            pool.rounds.removeIf(id -> !(world.getEntity(id) instanceof ProjectileEntity shot)
                    || shot.isRemoved() || !shot.getCommandTags().contains(ROUND_TAG));
            if (pool.rounds.size() + pool.reserved >= MAX_LIVE_ROUNDS) return false;
        }
        pool.reserved++;
        try {
            var shot = WeaponCore.fireProjectile(cfg);
            if (shot == null) return false;
            shot.addCommandTag(ROUND_TAG);
            pool.rounds.add(shot.getUuid());
            pool.shots++;
            if (++shotIndex == shape.rounds) {
                finish(pool,drone,now);
                drone.setPhase(DroneAi.Phase.BREAK);
            } else ready = now + 3;
            return true;
        } finally { pool.reserved--; }
    }

    private void finish(Budget pool, DroneEntity drone, long now) {
        pool.lanes.remove(drone.getUuid());
        targetId=null;
        restUntil=now+REST_TICKS;
    }
}
