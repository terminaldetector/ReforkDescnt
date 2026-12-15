package com.terminaldetector.drmd.physics;

import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.portal.gun.PortalMotionAccess;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Runtime states on a living actor. The normal travel, gravity, deck and portal
 * solvers still own the one actual move, including the collision-reduced velocity. */
public final class GravityMobMotion {
    public enum Phase { FREE, HELD, THROWN }
    public interface Tracked {
        long drmd$gravityUntil();
        void drmd$gravityUntil(long tick);
    }
    public interface CreeperLanding {
        void drmd$igniteOnLanding();
    }

    private static final int FLIGHT_TICKS=40;
    private static final long HELD=-1;
    private static final Map<UUID,Flight> FLIGHTS=new HashMap<>();
    private static final class Flight {
        final MobEntity mob;
        final UUID owner;
        final int launchedAge;
        final boolean survival;
        long crossed=Long.MIN_VALUE;

        Flight(ServerPlayerEntity player,MobEntity mob) {
            this.mob=mob;
            owner=player.getUuid();
            launchedAge=mob.age;
            survival=player.interactionManager.getGameMode()==GameMode.SURVIVAL;
        }
    }

    private GravityMobMotion() {}

    public static Phase phase(Entity actor) {
        if (!(actor instanceof Tracked tracked)) return Phase.FREE;
        long until=tracked.drmd$gravityUntil();
        if (until==HELD) return Phase.HELD;
        return until>0 && until>actor.getWorld().getTime() ? Phase.THROWN : Phase.FREE;
    }

    public static int remaining(Entity actor) {
        if (!(actor instanceof Tracked tracked)) return 0;
        return (int)Math.clamp(tracked.drmd$gravityUntil()-actor.getWorld().getTime(),0L,FLIGHT_TICKS);
    }

    static void grabbed(MobEntity mob) {
        FLIGHTS.remove(mob.getUuid());
        ((Tracked)mob).drmd$gravityUntil(HELD);
        mob.fallDistance=0;
        if (mob instanceof CreeperEntity creeper) creeper.setFuseSpeed(-1);
    }

    static void released(MobEntity mob) {
        if (phase(mob)==Phase.HELD) ((Tracked)mob).drmd$gravityUntil(0);
    }

    static void thrown(ServerPlayerEntity player,MobEntity mob) {
        FLIGHTS.put(mob.getUuid(),new Flight(player,mob));
        ((Tracked)mob).drmd$gravityUntil(mob.getWorld().getTime()+FLIGHT_TICKS);
        mob.getNavigation().stop();
        mob.setOnGround(false);
        mob.fallDistance=0;
        mob.velocityModified=true;
    }

    /** Called on committed transfers only. A source-side wall cannot count
     * as a landing on the destination side or supply next tick's friction. */
    public static void crossed(MobEntity mob) {
        var flight=FLIGHTS.get(mob.getUuid());
        if (flight==null || flight.mob!=mob) return;
        flight.crossed=mob.getWorld().getTime();
        mob.setOnGround(false);
    }

    public static boolean crossedThisTick(Entity actor) {
        var flight=FLIGHTS.get(actor.getUuid());
        return flight!=null && flight.mob==actor && flight.crossed==actor.getWorld().getTime();
    }

    static void clear() {
        for (var f : FLIGHTS.values()) ((Tracked)f.mob).drmd$gravityUntil(0);
        FLIGHTS.clear();
    }

    /** Run after portal and body contacts. No global entity discovery. */
    public static void tick(ServerWorld world) {
        if (FLIGHTS.isEmpty()) return;
        var it=FLIGHTS.values().iterator();
        while (it.hasNext()) {
            var flight=it.next();
            var mob=flight.mob;
            if (mob.getWorld()!=world) continue;
            boolean active=mob.isAlive() && !mob.isRemoved() && !mob.hasVehicle()
                    && world.getEntity(mob.getUuid())==mob && phase(mob)==Phase.THROWN;
            if (active && (mob.age==flight.launchedAge || crossedThisTick(mob))) continue;
            if (active) {
                boolean contact=mob.horizontalCollision || mob.verticalCollision || mob.isOnGround();
                if (mob instanceof CreeperEntity creeper && flight.survival) {
                    var owner=world.getServer().getPlayerManager().getPlayer(flight.owner);
                    if (owner!=null && owner.getWorld()==world && owner.isAlive()
                            && owner.interactionManager.getGameMode()==GameMode.SURVIVAL) {
                        contact |= touchesTarget(world,owner,creeper);
                        if (contact && WorldEditSafety.mayChange(world,creeper.getBlockPos(),owner))
                            ((CreeperLanding)creeper).drmd$igniteOnLanding();
                    }
                }
                if (!contact) continue;
            }
            ((Tracked)mob).drmd$gravityUntil(0);
            it.remove();
        }
    }

    private static boolean touchesTarget(ServerWorld world,ServerPlayerEntity owner,CreeperEntity mob) {
        var previous=((PortalMotionAccess)mob).drmd$portalMovementStart(world.getServer().getTicks());
        Vec3d delta=previous==null ? Vec3d.ZERO : previous.subtract(mob.getPos());
        if (!Double.isFinite(delta.lengthSquared()) || delta.lengthSquared()>16) return false;
        var box=mob.getBoundingBox();
        var end=box.getCenter();
        var start=end.add(delta);
        if (!WorldEditSafety.loadedSegment(world,start,end)) return false;
        for (var target : world.getEntitiesByClass(LivingEntity.class,box.stretch(delta).expand(.02),
                e -> e!=owner && e!=mob && e.isAlive() && !e.isSpectator() && !owner.isTeammate(e)
                && (!(e instanceof PlayerEntity p) || !p.isCreative() && owner.shouldDamagePlayer(p)))) {
            var bounds=target.getBoundingBox().expand(box.getLengthX()*.5,box.getLengthY()*.5,box.getLengthZ()*.5);
            if (bounds.contains(end) || bounds.raycast(start,end).isPresent()) return true;
        }
        return false;
    }
}
