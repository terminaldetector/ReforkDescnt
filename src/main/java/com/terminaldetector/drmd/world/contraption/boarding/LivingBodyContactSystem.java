package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.EntityType;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import net.minecraft.server.world.ServerWorld;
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

/** Native dry upright ground travel, followed by existing material contacts.
 * Native AI supplies steering and jump strength. A hull field sets their basis and post-move gravity.
 * Riders, fluids and active local fields retain their original movement owner.
 * Like existing hull/player/item contact, this core collision path remains active in STANDARD;
 * PhysicsProfile controls optional destruction/conversion, not already existing hull material. */
public final class LivingBodyContactSystem {
    private static final int MAX_ACTORS = 64, MAX_BODIES = 16;
    private static final double REACH = 4 + 512 * .05;
    private static final Map<ServerWorld, Map<UUID, Pending>> PENDING = new WeakHashMap<>();
    private static final Map<ServerWorld, Map<UUID, Support>> SUPPORTS = new WeakHashMap<>();
    private record Support(WeakReference<LivingEntity> actor, long tick, Vec3d position, DeckMotor motor,
                           int deck, int field) {}
    private static final class Pending {
        final WeakReference<LivingEntity> actor;
        final long tick;
        final Vec3d start, moving, previousSurface;
        final double drag, gravity;
        final int deck, field;
        final Quat frame;
        Vec3d nativeEnd;
        Pending(LivingEntity actor, Vec3d moving, double drag, Support support) {
            this.actor = new WeakReference<>(actor); tick = actor.getWorld().getTime();
            start = actor.getPos(); this.moving = moving; this.drag = drag;
            gravity = actor.getFinalGravity();
            deck = support == null ? -1 : support.deck;
            field = support == null ? -1 : support.field;
            previousSurface = support == null ? Vec3d.ZERO : support.motor.carrier();
            frame = support == null ? Quat.IDENTITY : support.motor.frame();
        }
    }
    private LivingBodyContactSystem() {}
    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(LivingBodyContactSystem::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> {PENDING.remove(world); SUPPORTS.remove(world);});
    }
    private static boolean eligible(LivingEntity actor) {
        var type=actor.getType();
        boolean ground=ActorFrames.supported(actor)||type==EntityType.STRIDER||type==EntityType.IRON_GOLEM
            ||type==EntityType.RAVAGER||type==EntityType.SNOW_GOLEM||type==EntityType.MOOSHROOM
            ||type==EntityType.HORSE||type==EntityType.DONKEY||type==EntityType.MULE
            ||type==EntityType.CAT||type==EntityType.WOLF||type==EntityType.GOAT;
        double width=actor instanceof TripodEntity?30:3,height=actor instanceof TripodEntity?50:4;
        return ground && actor.getWorld() instanceof ServerWorld
            && actor.isAlive() && actor.getPose() == EntityPose.STANDING && !actor.isBaby()
            && !actor.hasNoGravity() && !actor.hasNoDrag() && !actor.hasVehicle() && !actor.hasPassengers()
            && !actor.noClip && !actor.isTouchingWater() && !actor.isInLava() && !actor.isFallFlying()
            && !actor.isClimbing() && !actor.inPowderSnow && !ActorFrames.active(actor)
            && !actor.hasStatusEffect(StatusEffects.LEVITATION) && !actor.hasStatusEffect(StatusEffects.SLOW_FALLING)
            && GravityFields.sample(actor.getWorld(), actor.getPos()) == null
            && Double.isFinite(actor.getVelocity().lengthSquared()) && actor.getVelocity().lengthSquared() <= 64
            && actor.getWidth() > 0 && actor.getWidth() <= width && actor.getHeight() > 0 && actor.getHeight() <= height;
    }
    private static Support previous(ServerWorld world, LivingEntity actor) {
        var supports=SUPPORTS.get(world);
        var support=supports==null?null:supports.get(actor.getUuid());
        return support!=null && support.actor.get()==actor && support.tick==world.getTime()-1
                && support.position.squaredDistanceTo(actor.getPos())<1e-10 ? support : null;
    }

    /** Motion at time zero is the same physical pose on either side of the
     * hull's tick. Reject a switched-off field or an edit that removed a deck. */
    private static DeckMotor motor(LivingEntity actor, boolean jump) {
        if (!(actor instanceof net.minecraft.entity.mob.MobEntity) || !(actor.getWorld() instanceof ServerWorld world)
                || !world.getServer().isOnThread()) return null;
        var last=previous(world,actor);
        if (last==null || (jump ? last.deck<0 || !actor.isOnGround() : last.field<0) || !eligible(actor)) return null;
        if (last.field>=0) {
            var field=BodySpatialIndex.find(world,last.field).orElse(null);
            if (field==null) return null;
            var motion=field.boardingMotion();
            if (motion.gravity(BoardingSystem.pure(actor.getBoundingBox().getCenter()),0).isEmpty()
                    || motion.gravityUp(0).dot(PassengerFrame.up(last.motor.frame()))<.99999) return null;
        }
        if (!jump) return last.motor;
        var deck=BodySpatialIndex.find(world,last.deck).orElse(null);
        if (deck==null) return null;
        var box=DynamicBodyAttachment.box(BoardingSystem.pure(actor.getPos()),actor.getWidth(),actor.getHeight());
        var up=PassengerFrame.up(last.motor.frame());
        for (var hit:deck.boardingMotion().query(0).contacts(box,.01))
            if (hit.penetration()<=.2 && hit.normal().dot(up)>.6) return last.motor;
        return null;
    }

    public static DeckMotor jumpMotor(LivingEntity actor) {return motor(actor,true);}

    public static Vec3d steer(LivingEntity actor,Vec3d input) {
        if (input.lengthSquared()==0) return input;
        var motor=motor(actor,false);
        return motor==null ? input : motor.input(input);
    }

    private static List<BlockBodyEntity> nearby(LivingEntity actor, Vec3d delta) {
        return BodySpatialIndex.querySwept(actor.getWorld(), actor.getBoundingBox(), delta, REACH);
    }
    private static boolean interacts(LivingEntity actor, BodyMotion body, Vec3d delta) {
        if (body.hasGravity()) {
            var centre=BoardingSystem.pure(actor.getBoundingBox().getCenter());
            if (body.gravity(centre,0).isPresent() || body.gravity(centre,1).isPresent()
                    || body.gravity(centre.plus(BoardingSystem.pure(delta)),1).isPresent()) return true;
        }
        var box = DynamicBodyAttachment.box(BoardingSystem.pure(actor.getPos()), actor.getWidth(), actor.getHeight());
        double margin = .01 + body.travelBound();
        var start = body.query(0);
        return start.hasContact(box, margin) || body.query(1).hasContact(box, margin)
            || start.sweep(box, BoardingSystem.pure(delta), body.position(1).minus(body.position(0))).isPresent();
    }
    /** One actual native applyMovementInput move; its acceleration and later drag/gravity still run.
     * False means unowned native behavior, including UNKNOWN and unsupported actors. */
    public static boolean deferMove(LivingEntity actor, Vec3d delta, float slipperiness, boolean grounded) {
        if (!(actor.getWorld() instanceof ServerWorld world) || !(actor instanceof net.minecraft.entity.mob.MobEntity)
            || !world.getServer().isOnThread() || !Double.isFinite(delta.lengthSquared()) || delta.lengthSquared()>64) return false;
        var bodies=nearby(actor,delta);
        var support=previous(world,actor);
        if((bodies.isEmpty()&&support==null)||bodies.size()>MAX_BODIES||!eligible(actor))return false;
        var pending=PENDING.get(world);
        if(pending!=null&&(pending.size()>=MAX_ACTORS||pending.containsKey(actor.getUuid())))return false;
        boolean touched = false;
        double reach = .5;
        for (var body : bodies) {
            var motion = body.boardingMotion();
            if (interacts(actor, motion, delta)) {
                touched = true;
                reach = Math.max(reach, .5 + motion.travelBound());
            }
        }
        if (!touched && support == null) return false;
        var geometry = new LooseItemWorldMotion(actor);
        if (!geometry.available(actor.getBoundingBox().stretch(delta).expand(reach))
            || !world.isSpaceEmpty(actor, actor.getBoundingBox().contract(1e-7))) return false;
        double drag = grounded ? slipperiness * .91f : .91f; // same dry native float operator
        if (!Double.isFinite(drag) || drag < 0 || drag > 1) return false;
        PENDING.computeIfAbsent(world, ignored -> new LinkedHashMap<>()).put(actor.getUuid(), new Pending(actor, delta, drag, support));
        return true;
    }
    public static void nativeFinished(LivingEntity actor) {
        if (!(actor.getWorld() instanceof ServerWorld world)) return;
        var map = PENDING.get(world); var p = map == null ? null : map.get(actor.getUuid());
        if (p != null && p.actor.get() == actor && p.tick == world.getTime()) p.nativeEnd = actor.getVelocity();
    }
    /** Admission can change after native travel. Finish its withheld move once through the same
     * loaded-only native geometry; keep the already computed post-travel velocity/any later impulse.
     * No hull force/carrier, second travel, gravity or damping runs on this fallback path. */
    private static void nativeFallback(LivingEntity actor, Pending p) {
        var postTravel = actor.getVelocity();
        var geometry = new LooseItemWorldMotion(actor);
        geometry.move(BoardingSystem.pure(actor.getPos()), Quat.IDENTITY, BoardingSystem.pure(p.moving));
        actor.setVelocity(postTravel);
        actor.velocityModified = true; actor.velocityDirty = true;
    }
    /** Runs once, after hull/joint solving. No second living tick, manual AI, player transport or pose following. */
    public static void tick(ServerWorld world) {
        var map = PENDING.remove(world);
        var supports = SUPPORTS.computeIfAbsent(world, ignored -> new LinkedHashMap<>());
        supports.entrySet().removeIf(e -> e.getValue().tick < world.getTime() - 1 || e.getValue().actor.get() == null);
        if (map == null) return;
        var ordered = new ArrayList<>(map.values());
        ordered.sort(Comparator.comparingInt(p -> p.actor.get() == null ? Integer.MAX_VALUE : p.actor.get().getId()));
        var motions = new HashMap<Integer, BodyMotion>();
        var changed = new LinkedHashMap<Integer, BlockBodyEntity>();
        for (var p : ordered) {
            var actor = p.actor.get();
            if (actor == null) continue;
            supports.remove(actor.getUuid());
            if (actor.getWorld() != world || !actor.isAlive() || p.tick != world.getTime() || p.nativeEnd == null
                || !actor.getPos().equals(p.start)) continue; // external transfer/pose wins, never rewind
            if (!eligible(actor)) {nativeFallback(actor, p); continue;}
            var external = actor.getVelocity().subtract(p.nativeEnd);
            var moving = p.moving.add(external);
            if (!Double.isFinite(moving.lengthSquared()) || moving.lengthSquared()>64) {nativeFallback(actor, p); continue;}
            var bodies = nearby(actor, moving);
            if (bodies.size() > MAX_BODIES) {nativeFallback(actor, p); continue;}
            var near = new ArrayList<BodyMotion>();
            for (var body : bodies) {
                var motion = motions.computeIfAbsent(body.getId(), ignored -> body.boardingMotion());
                if (interacts(actor, motion, moving)) {
                    near.add(motion); changed.put(body.getId(), body);
                }
            }
            var geometry = new LooseItemWorldMotion(actor);
            double reach = near.stream().mapToDouble(BodyMotion::travelBound).max().orElse(0) + .5;
            if (!geometry.available(actor.getBoundingBox().stretch(moving).expand(reach))) {nativeFallback(actor, p); continue;}
            var state = new DynamicBodyAttachment.State(BoardingSystem.pure(actor.getPos()),
                BoardingSystem.pure(moving).scaled(20), false, p.deck, Quat.IDENTITY, p.field);
            double mass=actor instanceof TripodEntity walker?walker.physicsMass():1;
            var drag = new Vec3d(p.drag, .98F, p.drag);
            var contact = DynamicBodyAttachment.nativeContact(state, near, actor.getWidth(), actor.getHeight(),
                    geometry, mass, BoardingSystem.pure(drag), BoardingSystem.pure(p.previousSurface).scaled(20));
            var after = contact.state();
            // Vanilla applies scalar gravity after movement. Keep all unrelated
            // travel effects and late impulses, replacing only the gravity term.
            var next = p.nativeEnd.add(external).subtract(moving.multiply(drag))
                    .add(BoardingSystem.mc(after.velocity().scaled(.05)));
            if (contact.field()!=null) {
                var local = BoardingSystem.mc(contact.field().acceleration(1).scaled(.05*.05));
                next = next.add(local.add(0,p.gravity,0).multiply(.98F));
            }
            actor.setVelocity(next);
            actor.setOnGround(actor.isOnGround() || after.grounded());
            if (after.grounded()) actor.fallDistance=0;
            if ((after.grounded() || contact.field()!=null) && supports.size()<MAX_ACTORS) {
                Vec3d carrier=after.grounded()?BoardingSystem.mc(contact.carrier().scaled(.05)):Vec3d.ZERO;
                var frame=contact.field()==null ? Quat.IDENTITY
                        : DeckMotor.align(p.field==after.gravityOwner()?p.frame:Quat.IDENTITY,contact.field().gravityUp(1));
                supports.put(actor.getUuid(),new Support(new WeakReference<>(actor),world.getTime(),actor.getPos(),
                        new DeckMotor(frame,carrier),after.support(),after.gravityOwner()));
            }
            actor.velocityModified = true; actor.velocityDirty = true;
        }
        changed.values().forEach(BlockBodyEntity::publishPhysicsState);
    }
}
