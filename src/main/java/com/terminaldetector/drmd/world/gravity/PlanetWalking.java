package com.terminaldetector.drmd.world.gravity;

import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

/** A fallback for the existing checked standing frames. Never registers a global emitter. */
final class PlanetWalking {
    static final String LABEL = "Planet";
    private PlanetWalking() {}

    /** Keep ordinary walking near the north pole. Hysteresis avoids flipping ownership
     * at the boundary, and a small angular deadband avoids remounting on every step. */
    static Vec3d up(Vec3d pull, Vec3d previous) {
        double squared = pull.lengthSquared();
        if (!(squared >= .05 * .05) || !Double.isFinite(squared)) return null;
        var target = pull.multiply(-1 / Math.sqrt(squared));
        if (squared >= .99 && target.y >= (previous == null ? .98 : .99)) return null;
        if (previous != null && previous.squaredDistanceTo(target) < .0001) return previous;
        // Preserve the exact cardinal frame required by the native walker adapter.
        if (Math.abs(target.x) > .99995) return new Vec3d(Math.signum(target.x), 0, 0);
        if (Math.abs(target.y) > .99995) return new Vec3d(0, Math.signum(target.y), 0);
        if (Math.abs(target.z) > .99995) return new Vec3d(0, 0, Math.signum(target.z));
        return target;
    }

    private static boolean dry(LivingEntity actor) {
        return actor.isAlive() && !actor.noClip && !actor.hasVehicle() && !actor.hasPassengers()
                && !actor.isSleeping() && !actor.isFallFlying() && !actor.isClimbing()
                && !actor.isTouchingWater() && !actor.isInLava() && !actor.inPowderSnow
                && !actor.hasStatusEffect(StatusEffects.LEVITATION) && !actor.hasStatusEffect(StatusEffects.SLOW_FALLING);
    }

    private static boolean hullNearby(LivingEntity actor) {
        // Leave room for the normal boarding sweep to take over before actual contact.
        return !BodySpatialIndex.query(actor.getWorld(), actor.getBoundingBox()
                .expand(4 + Math.min(8, actor.getVelocity().length()))).isEmpty();
    }

    static Vec3d playerUp(ServerPlayerEntity player, Vec3d previous) {
        if (PlanetScale.of(player.getWorld()) == null || !dry(player) || player.getAbilities().flying
                || FootGravitySystem.savedNoGravity(player, player.hasNoGravity())
                || player.getPose()!=EntityPose.STANDING && player.getPose()!=EntityPose.CROUCHING) return null;
        var pull = FlightEnvironment.ambientPull(player.getWorld(), player.getPos());
        // The foot motor has fixed terrestrial acceleration. Lunar flight and transfer
        // space retain their own controls, including the zero-force lunar centre.
        if (pull.lengthSquared() < .999999) return null;
        var target = up(pull, previous);
        if (target == null || hullNearby(player)
                || com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(player)
                || com.terminaldetector.drmd.world.subspace.SubspaceSystem.insideOrigin(player) != null) return null;
        return target;
    }

    static GravityFields.Sample mobField(LivingEntity actor) {
        if (!(actor instanceof MobEntity) || !(actor.getWorld() instanceof ServerWorld world)
                || PlanetScale.of(world) == null || !ActorFrames.supported(actor) || actor.hasNoGravity()
                || !dry(actor) || actor.getPose() != EntityPose.STANDING) return null;
        var pull = FlightEnvironment.celestialPull(world, actor.getPos());
        var target = up(pull, ActorFrames.active(actor) ? ActorFrames.up(actor) : null);
        if (target == null || hullNearby(actor)) return null;
        float strength = (float) pull.length();
        return new GravityFields.Sample(target.negate(), strength, strength, LABEL);
    }
}
