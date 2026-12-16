package com.terminaldetector.drmd.world.gravity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.lang.ref.WeakReference;

/**
 * Local gravity for non-player living entities (mobs).
 *
 * <p>Players use {@link FootGravitySystem}. Supported ground actors share checked in-place
 * frames; native constrained actors retain their attachment/phase controller. Other living
 * families receive only the sampled force, without borrowing ground mounts, snap or drag.
 */
public final class EntityGravitySystem {
	private static final double GRAVITY = 0.06;
	private static final double STICK = 1.6;

	private static final class MobState {
		final WeakReference<LivingEntity> actor;
		final WeakReference<net.minecraft.world.World> world;
		Vec3d fieldUp;
		boolean planet;
		MobState(LivingEntity entity,Vec3d up) {
			actor=new WeakReference<>(entity);world=new WeakReference<>(entity.getWorld());fieldUp=up;
		}
		boolean owns(Entity entity){return actor.get()==entity && world.get()==entity.getWorld();}
	}

	private static final Map<UUID, MobState> STATE = new ConcurrentHashMap<>();
	private static final Set<LivingEntity> THROWN_FRAMES =
			java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	private EntityGravitySystem() {}

	public static void clear() {
		for(MobState state:STATE.values()) {
			LivingEntity entity=state.actor.get();
			if(entity!=null && state.owns(entity))ActorFrames.tryRelease(entity);
		}
		STATE.clear();THROWN_FRAMES.clear();GravityClusterInterest.clear();
	}

	/** Keep the launched actor's collision-safe pose and momentum until its upright box fits. */
	public static void releasedByThrow(LivingEntity entity) {
		if (ActorFrames.active(entity)) THROWN_FRAMES.add(entity);
	}

	/** Discover only the walker already starting a dry step, never scan planetary
	 * volumes. Its safe frame suppresses vanilla acceleration immediately. The
	 * ordinary server gravity pass remains the sole owner of force and contacts. */
	public static void admitPlanetWalker(LivingEntity actor) {
		if (!(actor instanceof net.minecraft.entity.mob.MobEntity mob)
				|| !(actor.getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread()
				|| STATE.containsKey(actor.getUuid()) || THROWN_FRAMES.contains(actor)) return;
		var natural = PlanetWalking.mobField(actor);
		if (natural == null || GravityFields.sample(world, actor.getPos()) != null
				|| com.terminaldetector.drmd.physics.GravyPhysics.controls(mob)) return;
		var up = natural.upDir();
		if (!ActorFrames.trySetUp(actor, up) && !ActorFrames.trySupportPivot(actor, up)) return;
		var state = new MobState(actor, ActorFrames.up(actor));
		state.planet = true;
		STATE.put(actor.getUuid(), state);
	}

	static boolean planetFrame(LivingEntity actor) {
		var state = STATE.get(actor.getUuid());
		return state != null && state.planet && state.owns(actor)
				&& state.fieldUp.squaredDistanceTo(ActorFrames.up(actor)) < 1e-12;
	}

	/** Suppress only the standard scalar acceleration, never the entity's saved NoGravity flag. */
	public static boolean suppressesVanillaGravity(Entity entity) {
		if(entity.getWorld().isClient || !(entity instanceof LivingEntity living)
				|| living instanceof PlayerEntity || !living.isAlive() || living.hasVehicle())return false;
        if (living instanceof net.minecraft.entity.mob.MobEntity held
                && com.terminaldetector.drmd.physics.GravyPhysics.controls(held)) return true;
		MobState state=STATE.get(entity.getUuid());
		if(state!=null && state.owns(entity))return true;
		// A newly registered or restored walker can already have its checked
		// ceiling/wall pose before the first server gravity pass. Letting even
		// one native world-Y impulse through here launches it off that support.
		// This is a read-only admission: the ordinary field pass still owns
		// force, contact, jumps and release. Never infer a field from pose alone.
		if(!(living instanceof net.minecraft.entity.mob.MobEntity mob) || !ActorFrames.active(mob)
				|| !LocalSurfaceNavigation.framed(mob) || THROWN_FRAMES.contains(mob)
				|| com.terminaldetector.drmd.physics.GravyPhysics.controls(mob))return false;
		var field=GravityFields.sample(mob.getWorld(),mob.getPos());
		return field!=null && field.strength()>=.05f
				&& field.upDir().normalize().distanceTo(ActorFrames.up(mob))<1e-6;
	}

	public static void tick(MinecraftServer server) {
        Set<UUID> active=new HashSet<>();
        for(ServerWorld world:server.getWorlds()) {
            var essential=new java.util.LinkedHashMap<UUID,LivingEntity>();
            // Owned force/contact and safe-release work is never thinned by discovery budgets.
            for(var state:STATE.values()) {
                var actor=state.actor.get();
                if(actor!=null&&state.owns(actor)&&actor.getWorld()==world&&actor.isAlive()
                    &&world.getEntity(actor.getUuid())==actor)essential.put(actor.getUuid(),actor);
            }
            for(var actor:ActorFrames.tracked(world))essential.put(actor.getUuid(),actor);
            for(var actor:essential.values()){active.add(actor.getUuid());tickEntity(actor);}
            GravityClusterInterest.discover(world,essential.values(),active,actor->{active.add(actor.getUuid());tickEntity(actor);});
        }
        STATE.keySet().removeIf(id->!active.contains(id));
    }

	private static void tickEntity(LivingEntity entity) {
		if (entity instanceof PlayerEntity) return; // FootGravitySystem
		if (entity instanceof net.minecraft.entity.mob.MobEntity mob
				&& com.terminaldetector.drmd.physics.GravyPhysics.controls(mob)) {
			// The grip owns this collision-checked pose until release. Resume field sampling afterwards.
			THROWN_FRAMES.remove(entity);
			STATE.remove(entity.getUuid());
			return;
		}
		if (entity.hasVehicle()) {THROWN_FRAMES.remove(entity);ActorFrames.tryRelease(entity);STATE.remove(entity.getUuid());return;}

        var policy=ActorPhysicsProfile.gravityPolicy(entity);
        if(policy==ActorPhysicsProfile.GravityPolicy.NATIVE_CONSTRAINT) {
            THROWN_FRAMES.remove(entity);
            // Roosts, attachment faces and multipart phase controllers retain their own frame.
            // A live force lease from an earlier free-flight state must not survive attachment.
            if(ActorFrames.tryRelease(entity))STATE.remove(entity.getUuid());
            return;
        }

		GravityFields.Sample sample = GravityFields.sample(entity.getWorld(), entity.getPos());
		boolean planet = sample == null;
		if (planet) sample = PlanetWalking.mobField(entity);
		if (sample == null || sample.strength() < 0.05f) {
			if(!ActorFrames.tryRelease(entity) && (THROWN_FRAMES.contains(entity)
                    || !ActorFrames.trySupportPivot(entity, Vec3d.ZERO))) {
				if (THROWN_FRAMES.contains(entity)) {
					STATE.remove(entity.getUuid());
					return;
				}
				// Keep the safe body while its upright replacement is obstructed; retry next tick.
				STATE.put(entity.getUuid(),new MobState(entity,ActorFrames.up(entity)));
				entity.setVelocity(Vec3d.ZERO);entity.fallDistance=0;return;
			}
			THROWN_FRAMES.remove(entity);
			STATE.remove(entity.getUuid());
			return;
		}

		THROWN_FRAMES.remove(entity);
		Vec3d up = sample.upDir().normalize();
		MobState prev = STATE.get(entity.getUuid());
		if(prev!=null && !prev.owns(entity))prev=null;
        // Every unframed family has a predictable force-only fallback. Native pose, goals,
        // medium drag and propulsion remain theirs; unknown actors never borrow foot mounting.
        boolean forceOnly=policy==ActorPhysicsProfile.GravityPolicy.FORCE_ONLY;
        if(forceOnly) {
            // Retain the last collision-safe body if its native pose cannot fit yet.
            // The medium still owns propulsion, so retry the release on the next pass.
            ActorFrames.tryRelease(entity);
        } else {
			if(!ActorFrames.trySetUp(entity,up) && !ActorFrames.trySupportPivot(entity,up))return;
			up=ActorFrames.up(entity);
		}
		if (prev == null) {
			prev = new MobState(entity, up);
			STATE.put(entity.getUuid(), prev);
		} else prev.fieldUp = up;
		prev.planet = planet;

		entity.fallDistance = 0f;
		applyMobPhysics(entity, up,sample.strength(),forceOnly);
	}

	private static void applyMobPhysics(LivingEntity entity, Vec3d up,float strength,boolean forceOnly) {
		Vec3d down = up.negate();
		if(forceOnly) {
			// Native locomotion owns attitude, propulsion and medium drag. A field adds a force,
			// never a foot mount, artificial ground contact, snap or a velocity reset.
			entity.setVelocity(entity.getVelocity().add(down.multiply(GRAVITY*strength)));
			entity.velocityModified=true;entity.fallDistance=0;return;
		}
		boolean grounded = probe(entity, up);

		Vec3d vel = entity.getVelocity();
		if (!grounded) {
			vel = vel.add(down.multiply(GRAVITY*strength));
		} else {
			double into = vel.dotProduct(down);
			if (into > 0) vel = vel.subtract(down.multiply(into));
			snap(entity, up);
		}
		vel = vel.multiply(grounded ? 0.86 : 0.96);
		entity.setVelocity(vel);
		// LivingEntity.travel integrates this velocity during the actor's own next tick.
		// Advancing again here moved actors twice and bypassed their normal tick lifecycle.
		entity.velocityModified = true;
		entity.setOnGround(grounded);
		entity.fallDistance = 0f;
	}

	private static boolean probe(LivingEntity entity, Vec3d up) {
        if(entity instanceof net.minecraft.entity.mob.MobEntity actor&&LocalSurfaceNavigation.framed(actor))
            return actor instanceof net.minecraft.entity.mob.SpiderEntity spider?LocalSurfaceNavigation.contact(spider,up):LocalSurfaceNavigation.contact(actor,up);
		Vec3d from = entity.getPos().add(up.multiply(0.08));
		if(!WorldEditSafety.loadedSegment(entity.getWorld(),from,from.add(up.negate().multiply(STICK))))return false;
		var hit = entity.getWorld().raycast(new RaycastContext(
				from, from.add(up.negate().multiply(STICK)),
				RaycastContext.ShapeType.COLLIDER,
				RaycastContext.FluidHandling.NONE,
				entity));
		return hit.getType() == HitResult.Type.BLOCK
				&& hit.getPos().distanceTo(from) < STICK;
	}

	private static void snap(LivingEntity entity, Vec3d up) {
		Vec3d from = entity.getPos().add(up.multiply(0.08));
		if(!WorldEditSafety.loadedSegment(entity.getWorld(),from,from.add(up.negate().multiply(STICK))))return;
		var hit = entity.getWorld().raycast(new RaycastContext(
				from, from.add(up.negate().multiply(STICK)),
				RaycastContext.ShapeType.COLLIDER,
				RaycastContext.FluidHandling.NONE,
				entity));
		if (hit.getType() != HitResult.Type.BLOCK) return;
		double along = hit.getPos().subtract(entity.getPos()).dotProduct(up);
		if (Math.abs(along) < 0.05) return;
		double step = Math.max(-0.3, Math.min(0.3, along * 0.4));
		entity.move(MovementType.SELF, up.multiply(step));
	}
}
