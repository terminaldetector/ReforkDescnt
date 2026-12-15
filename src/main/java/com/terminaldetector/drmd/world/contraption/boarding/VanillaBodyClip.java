package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.BodyCollisionQuery;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** Synchronous material barrier for native movement on either side of the connection.
 * A deck motor is acquired only after contact. Walls, ceilings, ordinary walking
 * and mobs over the solver budget must not depend on acquiring that motor. */
public final class VanillaBodyClip {
    private static final ThreadLocal<Entity> SOLVING = new ThreadLocal<>();
    private static final Vec3 ZERO = new Vec3(0,0,0);
    private static final double SKIN = 1e-7;
    private VanillaBodyClip() {}

    /** Native world part of an already swept mob move. Fall-through moves still
     * use the barrier. Never disable another entity's contact in a nested move. */
    static void moveWorldOnly(Entity actor, Vec3d delta) {
        var previous = SOLVING.get();
        SOLVING.set(actor);
        try { actor.move(MovementType.SELF,delta); }
        finally { if (previous == null) SOLVING.remove(); else SOLVING.set(previous); }
    }

    public static Vec3d clip(LivingEntity actor, Vec3d allowed) {
        if (actor.noClip || actor.isSpectator() || actor.hasVehicle() || !actor.isAlive()
                || SOLVING.get()==actor || actor instanceof PlayerEntity p && BoardingPose.checkedMove(p)
                || !Double.isFinite(allowed.lengthSquared()) || allowed.lengthSquared()<1e-20) return allowed;
        var box=actor.getBoundingBox();
        if (box.minX>=box.maxX || box.minY>=box.maxY || box.minZ>=box.maxZ) return allowed;
        var world=actor.getWorld();
        // Sliding can turn a horizontal request into an uphill one. Projection
        // never lengthens the step, so this envelope also covers secondary hits.
        var nearby=BodySpatialIndex.querySwept(world,box,Vec3d.ZERO,allowed.length()+SKIN);
        if (nearby.isEmpty()) return allowed;
        var hulls=new ArrayList<BodyCollisionQuery>(nearby.size());
        for (var body:nearby) if (!body.cells().isEmpty()) hulls.add(body.collisionQuery());
        var delta=BoardingSystem.pure(allowed);
        var result=resolve(bounds(box),delta,hulls,slide->{
            // The instance method already did vanilla stepping. Only a redirected
            // step needs a fresh check against terrain, the border and other actors.
            // This static overload has no mixin and cannot re-enter the barrier.
            var move=BoardingSystem.mc(slide);
            var swept=box.stretch(move);
            if (!new LooseItemWorldMotion(actor).available(swept)) return ZERO;
            return BoardingSystem.pure(Entity.adjustMovementForCollisions(actor,move,box,world,
                    world.getEntityCollisions(actor,swept)));
        });
        return result==delta ? allowed : BoardingSystem.mc(result);
    }

    /** Vanilla accepts small differences between the requested packet endpoint
     * and player.move(). Reject only the unswept remainder that would re-enter
     * solid material. Ordinary packets matching the resolved pose cost no query. */
    public static boolean crosses(PlayerEntity player, double x, double y, double z) {
        if (player.noClip || player.isSpectator() || player.hasVehicle() || !player.isAlive()
                || BoardingPose.checkedMove(player)) return false;
        var delta=new Vec3d(x-player.getX(),y-player.getY(),z-player.getZ());
        if (!Double.isFinite(delta.lengthSquared()) || delta.lengthSquared()<1e-12) return false;
        var box=player.getBoundingBox();
        var bodies=BodySpatialIndex.querySwept(player.getWorld(),box,delta,SKIN);
        if (bodies.isEmpty()) return false;
        var actor=OrientedBox.axisAligned(bounds(box));
        var move=BoardingSystem.pure(delta);
        for (var body:bodies) {
            if (body.collisionQuery().sweepPassenger(actor,move,ZERO,
                    h->(1-h.fraction())*move.dot(h.normal()) < -1e-6).isPresent()) return true;
        }
        return false;
    }

    private static BodyBounds bounds(Box box) {
        return new BodyBounds(new Vec3(box.minX,box.minY,box.minZ),new Vec3(box.maxX,box.maxY,box.maxZ));
    }

    /** Sweep the actual entity box against each occupied local primitive. Recast
     * the complete redirected displacement, since vanilla commits a single move.
     * Never accept a partially resolved corner after exhausting the iteration cap. */
    static Vec3 resolve(BodyBounds bounds, Vec3 requested, List<BodyCollisionQuery> hulls,
                        UnaryOperator<Vec3> terrain) {
        var actor=OrientedBox.axisAligned(bounds);
        var delta=requested;
        for (int i=0; i<6; i++) {
            if (delta.lengthSquared()<1e-20) return ZERO;
            var step=delta;
            BodyCollisionQuery.Sweep first=null;
            for (var hull:hulls) {
                var hit=hull.sweepPassenger(actor,step,ZERO,h->step.dot(h.normal()) < -1e-12).orElse(null);
                if (hit!=null && (first==null || hit.fraction()<first.fraction())) first=hit;
            }
            if (first==null || first.fraction()>=1) return delta;
            double approach=-step.dot(first.normal());
            double stop=Math.max(0,first.fraction()-SKIN/approach);
            var projected=step.plus(first.normal().scaled(approach*(1-stop)));
            if (projected.lengthSquared()<1e-20) return ZERO;
            // A straight stop is a prefix of the already validated move, including
            // simple vertical landings. A slide changes its path and needs a new test.
            delta=step.cross(projected).lengthSquared()<1e-24 ? projected : terrain.apply(projected);
        }
        return ZERO;
    }
}
