package com.terminaldetector.drmd.physics;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.ai.FlightAttitude;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.RagdollEntity;
import com.terminaldetector.drmd.entity.mob.CyberMobEntity;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.world.gravity.ActorPhysicsProfile;
import com.terminaldetector.drmd.world.gravity.TransientGravityFields;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-authoritative physical-target manipulator shared by the three gravity weapons.
 *
 * <p>This is intentionally a bounded gameplay layer over the real D6 bodies, not a second rigid
 * body engine. It owns selection budgets, hold springs, rail alignment and launch policy. A
 * {@link PhysicsTarget} receives impulses/torque in physical units; light vanilla entities use one
 * adapter here, so weapon code never grows a separate {@code addVelocity} branch per gun.</p>
 */
public final class GravyPhysics {
	public enum Mode {
		SWARM(8, 32, 4.4, 28, 7, 2.4, 26, 0, 0),
		RAIL(1, 384, 3.6, 54, 11, 3.4, 42, 0, 0),
		SHIFT(1, 96, 4.0, 36, 9, 2.8, 25, 10, 20 * 8);

		private final int maxTargets;
		private final double maxMass;
		private final double holdDistance;
		private final double stiffness;
		private final double damping;
		private final double maxDeltaVelocity;
		private final double launchSpeed;
		private final double fieldRadius;
		private final int fieldTicks;

		Mode(int maxTargets, double maxMass, double holdDistance, double stiffness, double damping,
			 double maxDeltaVelocity, double launchSpeed, double fieldRadius, int fieldTicks) {
			this.maxTargets = maxTargets;
			this.maxMass = maxMass;
			this.holdDistance = holdDistance;
			this.stiffness = stiffness;
			this.damping = damping;
			this.maxDeltaVelocity = maxDeltaVelocity;
			this.launchSpeed = launchSpeed;
			this.fieldRadius = fieldRadius;
			this.fieldTicks = fieldTicks;
		}

		public int maxTargets() { return maxTargets; }
		public double maxMass() { return maxMass; }
		public double holdDistance() { return holdDistance; }
		public double launchSpeed() { return launchSpeed; }

		public boolean accepts(int currentCount, double currentMass, double nextMass) {
			return currentCount < maxTargets && Double.isFinite(nextMass) && nextMass > 0
					&& currentMass + nextMass <= maxMass + 1.0e-9;
		}
	}

	public record Held(UUID targetId, double mass) {}

	public record Grab(Mode mode, List<Held> targets) {
		public Grab {
			targets = List.copyOf(targets);
		}

		public double totalMass() {
			return targets.stream().mapToDouble(Held::mass).sum();
		}
	}

	private static final Map<UUID, Grab> GRABS = new ConcurrentHashMap<>();
	private record MobGrip(UUID owner, MobEntity mob) {}
	private static final Map<UUID, MobGrip> HELD_MOBS = new ConcurrentHashMap<>();
	private static final double MAX_TETHER_DISTANCE = 34;

	private GravyPhysics() {}

	/** Called only at a potential sleep transition, never while solving contacts. */
	public static boolean held(UUID target) {
		for (var grab : GRABS.values())
			for (var part : grab.targets())
				if (part.targetId().equals(target)) return true;
		return false;
	}

    /** Read the existing immutable formation. The transfer owns geometry and clearance. */
    public static List<Held> portalCargo(ServerPlayerEntity pilot) {
        var grab=GRABS.get(pilot.getUuid());
        return grab==null?List.of():grab.targets();
    }

    public static boolean transferable(ServerPlayerEntity pilot,Entity cargo) {
        return stillInReach(pilot,cargo) && !cargo.hasVehicle() && !cargo.hasPassengers();
    }

    /** The tool button carries no target ID. A shared pull or a formation does not
     * grant exclusive control over any of its members. */
    static Optional<UUID> exclusiveTarget(Map<UUID,Grab> grabs, UUID pilot, Mode mode) {
        var grab=grabs.get(pilot);
        if(grab==null || grab.mode()!=mode || grab.targets().size()!=1)return Optional.empty();
        UUID id=grab.targets().getFirst().targetId();
        for(var entry:grabs.entrySet()) {
            if(entry.getKey().equals(pilot))continue;
            for(var held:entry.getValue().targets())if(id.equals(held.targetId()))return Optional.empty();
        }
        return Optional.of(id);
    }

    public static Optional<BlockBodyEntity> heldModule(ServerPlayerEntity pilot,Mode mode) {
        var world=pilot.getServerWorld();
        if(!world.getServer().isOnThread())return Optional.empty();
        var id=exclusiveTarget(GRABS,pilot.getUuid(),mode);
        if(id.isEmpty() || !(world.getEntity(id.get()) instanceof BlockBodyEntity body)
                || !transferable(pilot,body) || body.detachedModule().isEmpty()
                || !mode.accepts(0,0,massOf(body)))return Optional.empty();
        return Optional.of(body);
    }

    /** Multiple pilots may be holding one piece. All must be on the same carrier. */
    public static boolean wholeFormation(Set<UUID> members) {
        for(var entry:GRABS.entrySet()){
            boolean pilot=members.contains(entry.getKey());
            for(var part:entry.getValue().targets())
                if(pilot!=members.contains(part.targetId()))return false;
        }
        return true;
    }

	public static boolean isHolding(ServerPlayerEntity player) {
		return player != null && GRABS.containsKey(player.getUuid());
	}

	public static Optional<Mode> activeMode(ServerPlayerEntity player) {
		Grab grab = player == null ? null : GRABS.get(player.getUuid());
		return grab == null ? Optional.empty() : Optional.of(grab.mode());
	}

	public static int heldCount(ServerPlayerEntity player) {
		Grab grab = player == null ? null : GRABS.get(player.getUuid());
		return grab == null ? 0 : grab.targets().size();
	}

	public static double heldMass(ServerPlayerEntity player) {
		Grab grab = player == null ? null : GRABS.get(player.getUuid());
		return grab == null ? 0 : grab.totalMass();
	}

	public static void release(ServerPlayerEntity player) {
		if (player == null) return;
		clearGrab(player.getUuid());
        com.terminaldetector.drmd.network.ModNetworking.weaponLoad(player,0);
		DescentPlayerData.get(player).setGravyGrabbing(false);
	}

	public static void clear() {
		GRABS.clear();
        for (var grip : HELD_MOBS.values()) GravityMobMotion.released(grip.mob());
        GravityMobMotion.clear();
        HELD_MOBS.clear();
	}

	private static void clearGrab(UUID player) {
		var grab = GRABS.remove(player);
		if (grab != null) for (Held held : grab.targets()) releaseMob(player, held);
	}

	private static void releaseMob(UUID player, Held held) {
		var grip = HELD_MOBS.get(held.targetId());
		if (grip != null && grip.owner().equals(player) && HELD_MOBS.remove(held.targetId(), grip))
            GravityMobMotion.released(grip.mob());
	}

	/** Server-only transient control. Never writes NoAI into an entity or its save. */
	public static boolean controls(MobEntity mob) {
		if (mob.getWorld().isClient || HELD_MOBS.isEmpty()) return false;
		var grip = HELD_MOBS.get(mob.getUuid());
		return grip != null && grip.mob() == mob;
	}

	private static boolean stillInReach(ServerPlayerEntity player, Entity target) {
		if (!canGrab(target) || target.squaredDistanceTo(player) > MAX_TETHER_DISTANCE * MAX_TETHER_DISTANCE) return false;
		var grip = HELD_MOBS.get(target.getUuid());
		return grip == null ? !(target instanceof MobEntity) : grip.mob() == target && grip.owner().equals(player.getUuid());
	}

	/** Use the registered wreck only if it still fits the original tool and its remaining formation. */
	public static void inheritDroneGrip(DroneEntity drone, RagdollEntity wreck) {
		rebindHeldMass(drone,wreck);
	}

	/** The drive stays on the surviving chassis. The separated pair starts
	 * unowned and may be selected independently through the ordinary grip. */
	public static void updateTripodGrip(com.terminaldetector.drmd.entity.mob.TripodEntity actor,RagdollEntity wreck) {
		if(!controls(actor))return;
		if(wreck!=null&&(!wreck.tripodHull()||!wreck.isAlive()
				||(wreck.tripodSections()&com.terminaldetector.drmd.entity.model.TripodWreckRig.CHASSIS)==0
				||!(actor.getWorld() instanceof ServerWorld world)||world.getEntity(wreck.getUuid())!=wreck
				||com.terminaldetector.drmd.world.contraption.PartGrip.held(wreck.getUuid())))return;
		rebindHeldMass(actor,wreck==null?actor:wreck);
	}

	private static void rebindHeldMass(MobEntity source,Entity target){
		var grip = HELD_MOBS.get(source.getUuid());
		if (grip == null || grip.mob() != source || source.getWorld() != target.getWorld()) return;
		var grab = GRABS.get(grip.owner());
		if (grab == null) return;
		var targets = new ArrayList<>(grab.targets());
		for (int i = 0; i < targets.size(); i++) {
			Held old = targets.get(i);
			if (!old.targetId().equals(source.getUuid())) continue;
			double mass = massOf(target);
			if (!grab.mode().accepts(targets.size() - 1, grab.totalMass() - old.mass(), mass)) return;
			targets.set(i, new Held(target.getUuid(), mass));
			var updated = new Grab(grab.mode(), targets);
			GRABS.put(grip.owner(), updated);
			if(source!=target && HELD_MOBS.remove(source.getUuid(), grip)) GravityMobMotion.released(source);
			var player = ((ServerWorld)source.getWorld()).getServer().getPlayerManager().getPlayer(grip.owner());
			if (player != null) com.terminaldetector.drmd.network.ModNetworking.weaponLoad(player,
					(float)(updated.totalMass() / grab.mode().maxMass()));
			return;
		}
	}

	/** Vanilla entities admitted by the one light-body adapter. Players remain opt-out. */
	public static boolean canGrab(Entity target) {
		return target != null && target.isAlive() && !(target instanceof PlayerEntity)
				&& (target instanceof PhysicsTarget || target instanceof LivingEntity || target instanceof ItemEntity);
	}

	public static double massOf(Entity target) {
		if (target instanceof PhysicsTarget physics) return clampMass(physics.physicsMass());
		if (target instanceof ItemEntity item) {
			return clampMass(.2 + Math.min(64, item.getStack().getCount()) * .035);
		}
		return clampMass(Math.max(.8, target.getWidth() * target.getHeight() * 2.2));
	}

	/** Begin a bounded capture from nearest-first candidates. */
	public static int tryGrab(ServerPlayerEntity player, Mode mode, List<? extends Entity> candidates) {
		if (player == null || mode == null || candidates == null || candidates.isEmpty()) return 0;
		List<Held> accepted = new ArrayList<>();
		Set<UUID> seen = new HashSet<>();
		double totalMass = 0;
		for (Entity target : candidates) {
			if (!canGrab(target) || target.getWorld() != player.getWorld() || !seen.add(target.getUuid())) continue;
            if (com.terminaldetector.drmd.world.contraption.FragmentCarry.held(target.getUuid())) continue;
			var other = HELD_MOBS.get(target.getUuid());
			if (other != null && !other.owner().equals(player.getUuid())) continue;
			double mass = massOf(target);
			if (!mode.accepts(accepted.size(), totalMass, mass)) continue;
			accepted.add(new Held(target.getUuid(), mass));
			totalMass += mass;
			if (accepted.size() >= mode.maxTargets()) break;
		}
		if (accepted.isEmpty()) return 0;
		clearGrab(player.getUuid());
		GRABS.put(player.getUuid(), new Grab(mode, accepted));
		for (Held held : accepted) {
			if (player.getServerWorld().getEntity(held.targetId()) instanceof MobEntity mob) {
				HELD_MOBS.put(held.targetId(), new MobGrip(player.getUuid(), mob));
                GravityMobMotion.grabbed(mob);
            }
		}
		DescentPlayerData.get(player).setGravyGrabbing(true);
        com.terminaldetector.drmd.network.ModNetworking.weaponLoad(player,(float)Math.min(1,totalMass/mode.maxMass()));
		return accepted.size();
	}

	/** Legacy single-target entry point kept for old commands/addons. */
	public static boolean tryGrab(ServerPlayerEntity player, Entity target, float ignoredMass) {
		if (target == null) return false;
		return tryGrab(player, Mode.RAIL, List.of(target)) == 1;
	}

	/** Spring-hold targets in a 6DoF-local formation in front of the player's eyes. */
	public static void tick(ServerPlayerEntity player) {
		Grab grab = GRABS.get(player.getUuid());
		if (grab == null) return;
		ServerWorld world = player.getServerWorld();
		Vec3d aim = safeAim(player);
		List<Held> active = new ArrayList<>(grab.targets().size());
		for (Held held : grab.targets()) {
			Entity target = world.getEntity(held.targetId());
			if (!stillInReach(player, target)) {
				releaseMob(player.getUuid(), held);
				continue;
			}
			active.add(held);
		}
		if (active.isEmpty()) {
			release(player);
			return;
		}
		boolean changed = active.size() != grab.targets().size();
		if (changed) {
			grab = new Grab(grab.mode(), active);
			GRABS.put(player.getUuid(), grab);
		}

		// Refresh nearby observers who entered range after capture, staggering different pilots.
		if (changed || ((player.age + player.getId()) & 15) == 0) {
			com.terminaldetector.drmd.network.ModNetworking.weaponLoad(player,
					(float) Math.min(1, grab.totalMass() / grab.mode().maxMass()));
		}

		for (int index = 0; index < active.size(); index++) {
			Held held = active.get(index);
			Entity target = world.getEntity(held.targetId());
			if (target == null) continue;
			Vec3d formation = formationOffset(grab.mode(), index, active.size(), aim);
			double radius = Math.max(target.getBoundingBox().getLengthX(),
					Math.max(target.getBoundingBox().getLengthY(), target.getBoundingBox().getLengthZ())) * .5;
			Vec3d holdPoint = player.getEyePos().add(aim.multiply(holdDistance(grab.mode(),radius))).add(formation);
			Vec3d centre = centreOf(target);
			Vec3d impulse = springImpulse(grab.mode(), holdPoint.subtract(centre), velocityOf(target), held.mass());
			if (target instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity body)
				body.attributeOrbitalImpact(player);
			applyImpulse(target, centre, impulse, held.mass());
			if (grab.mode() == Mode.RAIL && target instanceof PhysicsTarget physics) {
				alignLongAxis(physics, aim, held.mass());
			}
			if (target instanceof MobEntity mob) orientMob(mob, aim, DescentPlayerData.get(player).shipUp(player));
			if ((player.age & 7) == 0) drawTether(world, grab.mode(), player.getEyePos(), centre);
		}
	}

	/** Release the current formation as one volley. Returns the number of bodies actually launched. */
	public static int fling(ServerPlayerEntity player) {
		Grab grab = GRABS.get(player.getUuid());
        com.terminaldetector.drmd.network.ModNetworking.weaponLoad(player,0);
		DescentPlayerData.get(player).setGravyGrabbing(false);
		if (grab == null) return 0;
		try {
			return launchFormation(player, grab);
		} finally {
			clearGrab(player.getUuid());
		}
	}

	private static int launchFormation(ServerPlayerEntity player, Grab grab) {
		ServerWorld world = player.getServerWorld();
		Vec3d aim = safeAim(player);
		int launched = 0;
		for (int index = 0; index < grab.targets().size(); index++) {
			Held held = grab.targets().get(index);
			Entity target = world.getEntity(held.targetId());
			if (!stillInReach(player, target)) continue;
			Vec3d spread = formationOffset(grab.mode(), index, grab.targets().size(), aim).multiply(.12);
			Vec3d direction = aim.add(spread).normalize();
			Vec3d desiredVelocity = direction.multiply(grab.mode().launchSpeed());
			Vec3d impulse = desiredVelocity.subtract(velocityOf(target)).multiply(held.mass());
			impulse = clampVector(impulse, held.mass() * grab.mode().launchSpeed() * 1.5);
			if (target instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity body)
				body.attributeOrbitalImpact(player);
			applyImpulse(target, centreOf(target), impulse, held.mass());
			if (target instanceof MobEntity mob) {
                GravityMobMotion.thrown(player,mob);
				com.terminaldetector.drmd.world.gravity.EntityGravitySystem.releasedByThrow(mob);
            }
            if (!(target instanceof CreeperEntity)) GravityImpact.launched(player,target);
			if (grab.mode() == Mode.SHIFT) {
				if (target instanceof PhysicsTarget physics) physics.enablePhysicsGravity();
				TransientGravityFields.attach(world, target, direction, grab.mode().fieldRadius,
						1.35f, grab.mode().fieldTicks, "Gravity throw");
			}
			world.spawnParticles(grab.mode() == Mode.SHIFT ? ParticleTypes.REVERSE_PORTAL : ParticleTypes.ELECTRIC_SPARK,
					target.getX(), target.getBodyY(.5), target.getZ(), 12, .25, .25, .25, .08);
			launched++;
		}
		return launched;
	}

	private static void orientMob(MobEntity mob, Vec3d aim, Vec3d up) {
		if (ActorPhysicsProfile.bankedModel(mob)) {
			FlightAttitude.steer(mob, aim, 8, .05f);
			float bank = FlightAttitude.approachAngle(ActorPhysicsProfile.roll(mob),
					ShipAttitude.bankDegrees(aim, up), 8, .05f);
			if (mob instanceof DroneEntity drone) drone.setFlightRoll(bank);
			else if (mob instanceof CyberMobEntity cyber) cyber.setFlightRoll(bank);
		} else if (ActorFrames.supported(mob)) {
			ActorFrames.trySetUp(mob, up);
            if (mob.getTarget()==null || mob instanceof CreeperEntity)
                FlightAttitude.steer(mob, aim, 8, .05f);
		}
	}

	/** Legacy power argument is deliberately ignored: launch tuning now belongs to the mode profile. */
	public static void fling(ServerPlayerEntity player, float ignoredPower) {
		fling(player);
	}

	/** Pure spring calculation used by gameplay and unit tests. Velocities are blocks per second. */
	public static Vec3d springImpulse(Mode mode, Vec3d delta, Vec3d velocity, double mass) {
		if (mode == null || !finite(delta) || !finite(velocity)) return Vec3d.ZERO;
		mass = clampMass(mass);
		Vec3d acceleration = delta.multiply(mode.stiffness).subtract(velocity.multiply(mode.damping));
		return clampVector(acceleration.multiply(mass * .05), mass * mode.maxDeltaVelocity);
	}

	/** Keep the near end of a long rail body out of the player's camera while preserving small-body feel. */
	public static double holdDistance(Mode mode, double boundingRadius) {
		if(mode==null)return 0;
		if(mode!=Mode.RAIL || !Double.isFinite(boundingRadius))return mode.holdDistance();
		return mode.holdDistance()+Math.min(10,Math.max(0,boundingRadius-.5));
	}

	/** Stable ring in the plane perpendicular to aim; no world-Y assumption, so it survives roll. */
	public static Vec3d formationOffset(Mode mode, int index, int count, Vec3d aim) {
		if (mode != Mode.SWARM || count <= 1 || !finite(aim) || aim.lengthSquared() < 1.0e-10)
			return Vec3d.ZERO;
		Vec3d forward = aim.normalize();
		Vec3d reference = Math.abs(forward.y) < .9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
		Vec3d right = forward.crossProduct(reference).normalize();
		Vec3d up = right.crossProduct(forward).normalize();
		double angle = index * Math.PI * (3 - Math.sqrt(5));
		double radius = .62 + .18 * (index / 6);
		return right.multiply(Math.cos(angle) * radius).add(up.multiply(Math.sin(angle) * radius));
	}

	private static void alignLongAxis(PhysicsTarget physics, Vec3d aim, double mass) {
		physics.physicsLongAxis().ifPresent(rawAxis -> {
			if (!finite(rawAxis) || rawAxis.lengthSquared() < 1.0e-10) return;
			Vec3d axis = rawAxis.normalize();
			if (axis.dotProduct(aim) < 0) axis = axis.negate();
			Vec3d error = axis.crossProduct(aim);
			Vec3d angular = physics.physicsAngularVelocity();
			Vec3d torque = error.multiply(mass * 18).subtract(angular.multiply(mass * 4));
			physics.applyPhysicsTorque(clampVector(torque, mass * 28));
		});
	}

	private static void applyImpulse(Entity target, Vec3d point, Vec3d impulse, double mass) {
		if (!finite(impulse) || impulse.lengthSquared() < 1.0e-12) return;
		if (target instanceof PhysicsTarget physics) {
			physics.applyPhysicsImpulse(point, impulse);
			return;
		}
		// Vanilla velocity is blocks/tick; PhysicsTarget velocity is blocks/second.
		Vec3d tickDelta = impulse.multiply(1.0 / clampMass(mass) / 20.0);
		target.addVelocity(tickDelta.x, tickDelta.y, tickDelta.z);
		target.velocityModified = true;
		target.fallDistance = 0;
	}

	private static Vec3d velocityOf(Entity target) {
		return target instanceof PhysicsTarget physics
				? physics.physicsVelocity() : target.getVelocity().multiply(20);
	}

	private static Vec3d centreOf(Entity target) {
		return target instanceof PhysicsTarget physics ? physics.physicsCentre() : target.getBoundingBox().getCenter();
	}

	private static Vec3d safeAim(ServerPlayerEntity player) {
		Vec3d aim = WeaponCore.aimDir(player);
		return finite(aim) && aim.lengthSquared() > 1.0e-10 ? aim.normalize() : new Vec3d(0, 0, 1);
	}

	private static void drawTether(ServerWorld world, Mode mode, Vec3d from, Vec3d to) {
		// Leave the eye-side quarter empty: long-lived particles there fill the camera instead
		// of describing the tether, especially when SWARM holds several targets at once.
		for (int point = 2; point <= 3; point++) {
			Vec3d p = from.lerp(to, point / 4.0);
			world.spawnParticles(mode == Mode.SWARM ? ParticleTypes.END_ROD
						: mode == Mode.RAIL ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.REVERSE_PORTAL,
					p.x, p.y, p.z, 1, 0, 0, 0, 0);
		}
	}

	private static double clampMass(double mass) {
		return Double.isFinite(mass) ? Math.max(.2, Math.min(512, mass)) : 1;
	}

	private static Vec3d clampVector(Vec3d value, double maxLength) {
		if (!finite(value) || !Double.isFinite(maxLength) || maxLength <= 0) return Vec3d.ZERO;
		double squared = value.lengthSquared();
		return squared > maxLength * maxLength ? value.normalize().multiply(maxLength) : value;
	}

	private static boolean finite(Vec3d value) {
		return value != null && Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
	}
}
