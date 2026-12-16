package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** One deferred native drop move after hull/joint contacts, before player motors. No follower anchor. */
public final class LooseItemBodySystem {
    public enum Phase {NATIVE, DEFERRED, HOLD}
    private static final int MAX_PENDING = 128, MAX_BODIES = 16;
    private static final double HULL_REACH = 4 + 512 * .05;
    private static final Map<ServerWorld, PendingFrame> PENDING = new WeakHashMap<>();
    private record PendingFrame(long tick, Map<UUID, Pending> items) {}
    private static final class Pending {
        final WeakReference<ItemEntity> item;
        final long tick;
        final int age;
        final Vec3d start, velocity;
        final double gravity;
        final boolean canMerge;
        Vec3d drag, nativeEndVelocity;
        boolean nativeFinished;
        Pending(ItemEntity item) {
            this.item = new WeakReference<>(item); tick = item.getWorld().getTime(); age = item.age;
            start = item.getPos(); velocity = item.getVelocity(); gravity = item.getFinalGravity();
            canMerge = ((LooseItemBodyAccess)item).drmd$nativeCanMerge();
        }
    }
    private LooseItemBodySystem() {}
    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(LooseItemBodySystem::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> PENDING.remove(world));
    }
    private static boolean eligible(ItemEntity item) {
        return item.getClass() == ItemEntity.class && item.getWorld() instanceof ServerWorld && item.isAlive()
            && !item.hasNoGravity() && !item.hasVehicle() && !item.noClip
            && !item.isTouchingWater() && !item.isInLava() && item instanceof LooseItemBodyAccess
            && Double.isFinite(item.getVelocity().lengthSquared()) && item.getWidth() > 0 && item.getWidth() <= 1
            && item.getHeight() > 0 && item.getHeight() <= 1;
    }
    private static List<BlockBodyEntity> nearby(ItemEntity item, Vec3d velocity) {
        return BodySpatialIndex.querySwept(item.getWorld(), item.getBoundingBox(), velocity, HULL_REACH);
    }
    /** Called at the native dry-gravity boundary; water/lava/NoGravity/subclasses keep native behavior. */
    public static Phase prepare(ItemEntity item) {
        if (!eligible(item)) return Phase.NATIVE;
        var world = (ServerWorld)item.getWorld();
        if (!world.getServer().isOnThread()) throw new IllegalStateException("Loose item physics is server-owned");
        var bodies = nearby(item, item.getVelocity());
        if (bodies.isEmpty()) return Phase.NATIVE;
        if (bodies.size() <= MAX_BODIES) {
            boolean interacts = false;
            var delta = BoardingSystem.pure(item.getVelocity().add(gravityStep(item, item.getFinalGravity())));
            for (var body : bodies) {
                if (interacts(item, body, delta)) {
                    interacts = true;
                    break;
                }
            }
            if (!interacts) return Phase.NATIVE;
        }
        long tick = world.getTime();
        var frame = PENDING.get(world);
        if (frame == null || frame.tick != tick) {
            frame = new PendingFrame(tick, new LinkedHashMap<>());
            PENDING.put(world, frame);
        }
        var pending = frame.items;
        if (pending.size() >= MAX_PENDING || bodies.size() > MAX_BODIES) return Phase.HOLD;
        var motion = new LooseItemWorldMotion(item);
        if (!motion.available(item.getBoundingBox())) return Phase.HOLD;
        // An embedded/native noclip escape is outside this first adapter; retain its native owner.
        if (!world.isSpaceEmpty(item, item.getBoundingBox().contract(1e-7))) return Phase.NATIVE;
        pending.put(item.getUuid(), new Pending(item));
        return Phase.DEFERRED;
    }
    /** Null leaves the legacy dry item integrator in control. ZERO means a real vacuum. */
    public static Vec3d dryPull(ItemEntity item) {
        var world = item.getWorld();
        if (PlanetScale.of(world) != null) return FlightEnvironment.celestialPull(world, item.getPos());
        return MoonGravity.inFlightZone(world, item.getPos()) ? MoonGravity.relativePull(world, item.getPos()) : null;
    }
    private static Vec3d gravityStep(ItemEntity item, double gravity) {
        var pull = dryPull(item);
        return pull == null ? new Vec3d(0, -gravity, 0) : pull.multiply(gravity);
    }
    private static boolean interacts(ItemEntity item, BlockBodyEntity body, Vec3 delta) {
        var motion = body.boardingMotion();
        if (motion.hasGravity()) {
            var centre = BoardingSystem.pure(item.getBoundingBox().getCenter());
            if (motion.gravity(centre, 0).isPresent() || motion.gravity(centre, 1).isPresent()) return true;
        }
        var box = PassengerFrame.box(BoardingSystem.pure(item.getPos()), item.getWidth(), item.getHeight(), Quat.IDENTITY);
        double reach = .002 + motion.travelBound();
        if (body.boardingMotionPaused()) {
            // A later entity-order hull may not have published its current tick yet. Admit only
            // material within its bounded inertial reach, not the entire broadphase field sphere.
            reach += Math.min(512, body.physics().linearVelocity().length()) * .05
                + body.radius() * Math.min(2, body.physics().angularVelocity().length()) * .05;
        }
        var start = motion.query(0);
        if (start.hasContact(box, reach) || motion.query(1).hasContact(box, reach)) return true;
        return start.sweep(box, delta, motion.position(1).minus(motion.position(0))).isPresent();
    }
    private static Pending pending(ItemEntity item) {
        if (!(item.getWorld() instanceof ServerWorld world)) return null;
        var frame = PENDING.get(world); var p = frame == null ? null : frame.items.get(item.getUuid());
        return p != null && p.item.get() == item && p.tick == world.getTime() ? p : null;
    }
    public static void drag(ItemEntity item, double x, double y, double z) {
        var p = pending(item); if (p != null) p.drag = new Vec3d(x, y, z);
    }
    public static void nativeFinished(ItemEntity item) {
        var p = pending(item);
        if (p != null) {p.nativeFinished = true; p.nativeEndVelocity = item.getVelocity();}
    }
    public static void tick(ServerWorld world) {
        if (!world.getServer().isOnThread()) throw new IllegalStateException("Loose item contacts require the world thread");
        var frame = PENDING.remove(world); if (frame == null || frame.tick != world.getTime()) return;
        var ordered = new ArrayList<>(frame.items.values());
        ordered.sort(Comparator.comparingInt(p -> p.item.get() == null ? Integer.MAX_VALUE : p.item.get().getId()));
        var motions = new HashMap<Integer, BodyMotion>();
        var merges = new ArrayList<Pending>();
        for (var p : ordered) {
            var item = p.item.get();
            if (item == null || item.getWorld() != world || !item.isAlive() || p.tick != world.getTime()) continue;
            // External teleport/piston/transfer/pickup wins. Never rewind a real item to an old pose.
            if (!p.nativeFinished || p.drag == null || !item.getPos().equals(p.start) || !eligible(item)) continue;
            // A late impulse changes both the hull candidates and the loaded envelope.
            var moving = p.velocity.add(item.getVelocity().subtract(p.nativeEndVelocity));
            if (!Double.isFinite(moving.lengthSquared())) continue;
            var bodies = nearby(item, moving); if (bodies.size() > MAX_BODIES) continue;
            var near = new ArrayList<BodyMotion>();
            for (var body : bodies) {near.add(motions.computeIfAbsent(body.getId(), id -> body.boardingMotion()));}
            var geometry = new LooseItemWorldMotion(item, true);
            if (!geometry.available(item.getBoundingBox())) continue;
            double reach = near.stream().mapToDouble(BodyMotion::travelBound).max().orElse(0) + .5;
            // Prove the whole prospective envelope before a contact can react on a hull.
            if (!geometry.available(item.getBoundingBox().stretch(moving).expand(reach))) {
                item.setVelocity(moving);
                item.velocityModified = true; item.velocityDirty = true;
                continue;
            }
            var access=(LooseItemBodyAccess)item;
            var field=DynamicBodyAttachment.gravityAt(near,BoardingSystem.pure(item.getBoundingBox().getCenter()),
                    1,access.drmd$dropField(),access.drmd$dropSupport());
            var acceleration = field != null ? field.acceleration(1)
                    : BoardingSystem.pure(gravityStep(item, p.gravity)).scaled(400);
            var velocity=BoardingSystem.pure(moving).scaled(20).plus(acceleration.scaled(.05));
            var state=new DynamicBodyAttachment.State(BoardingSystem.pure(item.getPos()),velocity,false,
                    access.drmd$dropSupport(),Quat.IDENTITY,field==null?-1:field.id);
            var after=DynamicBodyAttachment.dropContact(state,near,item.getWidth(),item.getHeight(),geometry,BoardingSystem.pure(p.drag));
            access.drmd$rememberDeck(after.gravityOwner(),after.support());
            item.setVelocity(BoardingSystem.mc(after.velocity().scaled(.05)));
            item.setOnGround(item.isOnGround() || after.grounded());
            if (after.grounded() || field!=null && field.weightless()) item.fallDistance=0;
            if (!geometry.blockedUnknown()) ((LooseItemBodyAccess)item).drmd$finishBodyMove();
            item.velocityModified = true; item.velocityDirty = true;
            com.terminaldetector.drmd.world.portal.PortalTravel.afterDeferredMove(world, item, p.start);
            if (p.canMerge && item.age % (BlockPos.ofFloored(p.start).equals(item.getBlockPos()) ? 40 : 2) == 0)
                merges.add(p);
        }
        // All nearby drops finish physical movement first, then native stack merging sees final positions.
        for (var p : merges) {
            var item = p.item.get();
            if (item != null && item.isAlive() && item.getWorld() == world) ((LooseItemBodyAccess)item).drmd$nativeTryMerge();
        }
        BoardingSystem.publishReactions(world,motions.values());
    }
}
