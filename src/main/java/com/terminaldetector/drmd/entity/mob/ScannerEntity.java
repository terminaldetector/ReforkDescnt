package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.ai.FlightAttitude;
import com.terminaldetector.drmd.ai.DroneSquadCoordinator;
import com.terminaldetector.drmd.ai.ScannerContact;
import com.terminaldetector.drmd.ai.DroneNavigation;
import com.terminaldetector.drmd.ai.FlightRouteSpace;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.HostileEntity;
import com.terminaldetector.drmd.entity.model.FlightHullPose;
import com.terminaldetector.drmd.entity.model.ScannerRig;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.util.Identifier;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.EnumSet;

/**
 * Flying scanner — the roster's Descent-style sentry drone.
 *
 * <p>Hovers at a standoff, sidles around its target and runs a fixed firing cycle: one laser lance,
 * then three rockets launched one at a time from its rotating pod ring, then a recharge pause. The
 * cycle is deliberate rather than random so the pattern is learnable and dodgeable.
 *
 * <p>Turning goes through {@link FlightAttitude}, so it banks into its strafes and keeps rolling
 * cleanly when it climbs or dives vertically.
 */
public class ScannerEntity extends CyberMobEntity implements PhysicsTarget {
    private static final TrackedData<Integer> OPTICS=DataTracker.registerData(ScannerEntity.class,TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Byte> DISPLAY=DataTracker.registerData(ScannerEntity.class,TrackedDataHandlerRegistry.BYTE);
    private static final Identifier SENSOR_RANGE=Identifier.of("drmd","damaged_scanner_optics");
    private static final ScannerContact.Phase[] PHASES=ScannerContact.Phase.values();
    private int sweepTicks;
    private float aperture, previousAperture;

    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(OPTICS,ScannerRig.EYE_HP);
        builder.add(DISPLAY,(byte)0);
    }

    public int opticsHealth(){return dataTracker.get(OPTICS);}
    public ScannerContact.Phase scanPhase(){
        return opticsHealth()==0 || !isAlive()?ScannerContact.Phase.OFF:PHASES[dataTracker.get(DISPLAY)];
    }
    public float aperture(float delta){return MathHelper.lerp(delta,previousAperture,aperture);}

    private void updateOptics(int value) {
        int hp=MathHelper.clamp(value,0,ScannerRig.EYE_HP);
        dataTracker.set(OPTICS,hp);
        var range=getAttributeInstance(EntityAttributes.GENERIC_FOLLOW_RANGE);
        range.removeModifier(SENSOR_RANGE);
        if(hp<ScannerRig.EYE_HP)range.addTemporaryModifier(new EntityAttributeModifier(SENSOR_RANGE,
            hp==0?-1:-.8*(1-hp/(double)ScannerRig.EYE_HP),EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        if(hp==0) {
            contact.searched();
            flightRoute.stop();
            setTarget(null);
        }
    }

    @Override public void setTarget(LivingEntity target) {
        super.setTarget(target!=null && opticsHealth()==0?null:target);
    }

    private ScannerRig rig() {
        return new ScannerRig(physicsCentre(),FlightHullPose.physicalRotation(getYaw(),getPitch(),getFlightRoll()),getScale());
    }
    @Override public Vec3d physicsCentre(){return getBoundingBox().getCenter();}
    @Override public Vec3d physicsVelocity(){return getVelocity().multiply(20);}
    @Override public double physicsMass(){return Math.max(.8,getWidth()*getHeight()*2.2);}
    @Override public java.util.Optional<Vec3d> physicsRaycast(Vec3d a,Vec3d b){return rig().trace(a,b);}
    @Override public void applyPhysicsImpulse(Vec3d impact,Vec3d impulse){
        if(!getWorld().isClient && !hasVehicle() && Double.isFinite(impulse.lengthSquared())){
            addVelocity(impulse.multiply(.05/physicsMass()));
            velocityModified=true;
        }
    }
    @Override public void weaponHit(Vec3d point,Vec3d incoming,float amount) {
        if(!(getWorld() instanceof ServerWorld world)||!isAlive()||!Float.isFinite(amount)||amount<=0)return;
        PhysicsTarget.super.weaponHit(point,incoming,amount);
        // WeaponCore still owns the single shield/armour/hull damage path.
        if(opticsHealth()>0 && rig().hitsOptics(point)){
            updateOptics(opticsHealth()-Math.max(1,Math.round(amount)));
            world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,point.x,point.y,point.z,opticsHealth()==0?5:1,.03,.03,.03,0);
        }
    }
    private final ScannerContact contact = new ScannerContact();
    private final DroneNavigation flightRoute = new DroneNavigation(this);
	/** Firing phases, in cycle order. */
	public enum Fire { LASER, ROCKET_A, ROCKET_B, ROCKET_C, RECHARGE }

	private static final float LASER_COST = 12f;
	private static final float ROCKET_COST = 20f;
	private static final double STANDOFF = 14.0;

	private Fire fire = Fire.LASER;
	private float fireTimer;
	private float scanSpin;
	private double orbitPhase;

	public ScannerEntity(EntityType<? extends ScannerEntity> type, World world) {
		super(type, world);
		setNoGravity(true);
		configure(60f, 20f, 4f, 0.05f, 0.30f, 0f, 120f, 22f);
		orbitPhase = Math.random() * Math.PI * 2;
	}

	public static DefaultAttributeContainer.Builder createScannerAttributes() {
		return HostileEntity.createHostileAttributes()
				.add(EntityAttributes.GENERIC_MAX_HEALTH, 120)
				.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.42)
				.add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 8)
				.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64)
				.add(EntityAttributes.GENERIC_FLYING_SPEED, 0.9);
	}

	@Override
	protected void initGoals() {
		goalSelector.add(1, new ScannerCombatGoal(this));
		goalSelector.add(6, new ScannerPatrolGoal(this));
		HostileEnvironment.installTargets(this, this.targetSelector);
	}

	@Override
	public void tick() {
		super.tick();
		setNoGravity(true);
        if (getWorld().isClient) {
            var phase=scanPhase();
            previousAperture=aperture;
            float requested=switch(phase) {
                case OFF -> 0;
                case SWEEP -> .38f;
                case SEARCH -> .72f;
                case TRACK, RELAY -> 1;
            };
            aperture+=MathHelper.clamp(requested-aperture,-.1f,.1f);
            if(phase!=ScannerContact.Phase.OFF)scanSpin=(scanSpin+3+10*aperture)%360;
            return;
        }
        boolean enabled=opticsHealth()>0 && isAlive() && !isAiDisabled();
        if(enabled)DroneSquadCoordinator.tick(this,contact);
        dataTracker.set(DISPLAY,(byte)contact.phase(getWorld().getTime(),enabled).ordinal());
    }

	/** Client-side sensor ring spin, degrees. */
	public float getScanSpin() {
		return scanSpin;
	}

	public Fire getFirePhase() {
		return fire;
	}

	/**
	 * Advance the firing cycle. Each call either shoots and moves to the next phase, or ticks the
	 * dwell down. Rockets go out singly so the salvo reads as three distinct launches.
	 */
	private void advanceFire(LivingEntity target, float dt) {
		fireTimer -= dt;
		if (fireTimer > 0) return;
		Vec3d from = getPos().add(0, getHeight() * 0.55, 0);
        if(!FlightRouteSpace.clearSight(this,from,target.getEyePos(),42)){
            fireTimer=.2f;
            return;
        }
		Vec3d dir = aimAt(from, target);
		switch (fire) {
			case LASER -> {
				if (!drawEnergy(LASER_COST)) {
					fireTimer = 0.4f;
					return;
				}
				WeaponCore.FireConfig cfg = shot(from, dir, 2600f, 16f, DamageClass.ENERGY, 1.6f);
				cfg.colorR = 90; cfg.colorG = 255; cfg.colorB = 200;
				cfg.pierceCount = 1;
				fire(cfg);
				emitSound(SoundEvents.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.8f);
				fire = Fire.ROCKET_A;
				fireTimer = 0.7f;
			}
			case ROCKET_A, ROCKET_B, ROCKET_C -> {
				if (energy < ROCKET_COST || !DroneSquadCoordinator.heavyAttack(
						this, target, () -> launchRocket(from, dir, target, podOffset(fire)))) {
					fireTimer = 0.5f;
					return;
				}
				drawEnergy(ROCKET_COST);
				fire = switch (fire) {
					case ROCKET_A -> Fire.ROCKET_B;
					case ROCKET_B -> Fire.ROCKET_C;
					default -> Fire.RECHARGE;
				};
				fireTimer = fire == Fire.RECHARGE ? 2.6f : 0.45f;
			}
			case RECHARGE -> {
				fire = Fire.LASER;
				fireTimer = 0.3f;
			}
		}
	}

	/** Lateral spread so the three rockets visibly leave different pods. */
	private Vec3d podOffset(Fire phase) {
		double angle = switch (phase) {
			case ROCKET_A -> 0.0;
			case ROCKET_B -> Math.PI * 2 / 3;
			default -> Math.PI * 4 / 3;
		};
		Vec3d fwd = getRotationVec(1f);
		Vec3d right = com.terminaldetector.drmd.flight.ShipAttitude.levelRightOf(fwd);
		Vec3d up = com.terminaldetector.drmd.flight.ShipAttitude.levelUpOf(fwd);
		return right.multiply(Math.cos(angle) * 0.55).add(up.multiply(Math.sin(angle) * 0.55));
	}

	private boolean launchRocket(Vec3d from, Vec3d dir, LivingEntity target, Vec3d offset) {
		if (!FlightRouteSpace.clearSight(this, from, from.add(offset), 1)) return false;
		WeaponCore.FireConfig cfg = shot(from.add(offset), dir, 2000f, 22f, DamageClass.EXPLOSIVE, 5f);
		cfg.splashDamage = 26f;
		cfg.splashRadius = 110f;
		cfg.homing = true;
		cfg.turnRate = 62f;
		cfg.homeTarget = target;
		cfg.meshKind = ProjectileEntity.MESH_ROCKET;
		cfg.visualScale = 0.9f;
		cfg.colorR = 255; cfg.colorG = 120; cfg.colorB = 60;
		if (WeaponCore.fireProjectile(cfg) == null) return false;
		emitSound(SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.7f, 1.3f);
		return true;
	}

	private void emitSound(net.minecraft.sound.SoundEvent event, float volume, float pitch) {
		getWorld().playSound(null, getX(), getY(), getZ(), event, SoundCategory.HOSTILE, volume, pitch);
	}

	@Override
	public void writeCustomDataToNbt(NbtCompound nbt) {
		super.writeCustomDataToNbt(nbt);
		nbt.putString("firePhase", fire.name());
        nbt.putInt("ScannerOptics",opticsHealth());
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound nbt) {
		super.readCustomDataFromNbt(nbt);
        updateOptics(nbt.contains("ScannerOptics")?nbt.getInt("ScannerOptics"):ScannerRig.EYE_HP);
		if (nbt.contains("firePhase")) {
			try {
				fire = Fire.valueOf(nbt.getString("firePhase"));
			} catch (IllegalArgumentException ignored) {
				fire = Fire.LASER;
			}
		}
	}

	/** Seek a frozen coordinate with the same loaded-volume route solver as normal flight. */
	private void investigate(Vec3d point) {
		var delta = point.subtract(getBoundingBox().getCenter());
		if (delta.lengthSquared() <= 2.25) {
            // Sweep around the frozen fix for one short pass. Never read a hidden target pose.
            flightRoute.stop();
            setVelocity(getVelocity().multiply(.7));
            FlightAttitude.steer(this,Vec3d.fromPolar(18*MathHelper.sin(age*.22f),getYaw()+35),8f,1f/20f);
            if(++sweepTicks>=16){contact.searched();sweepTicks=0;}
		} else {
            sweepTicks=0;
			var heading = delta.normalize();
			var request = getVelocity().multiply(.72).add(heading.multiply(.42 * .28));
			setVelocity(flightRoute.steerFlyer(request, point, true));
			FlightAttitude.steer(this, heading, 8f, 1f / 20f);
		}
		velocityModified = true;
	}

	/** Hold a standoff, sidle around the target, keep the nose on it, run the fire cycle. */
	private static class ScannerCombatGoal extends Goal {
		private final ScannerEntity scanner;

		ScannerCombatGoal(ScannerEntity scanner) {
			this.scanner = scanner;
			setControls(EnumSet.of(Control.MOVE, Control.LOOK));
		}

        @Override public void stop() { scanner.flightRoute.stop(); }

		@Override
		public boolean canStart() {
			return scanner.opticsHealth()>0 && DroneSquadCoordinator.hostileContact(scanner, scanner.getTarget());
		}

		@Override
		public boolean shouldContinue() {
			return canStart();
		}

		@Override
		public void tick() {
			LivingEntity target = scanner.getTarget();
			if (target == null || !(scanner.getWorld() instanceof ServerWorld world)) return;
			long now = world.getTime();
			if (!DroneSquadCoordinator.track(scanner, target, scanner.contact)) {
				var point = scanner.contact.searchPoint(now);
				if (point != null) scanner.investigate(point);
				else scanner.setTarget(null);
				return;
			}
			scanner.sweepTicks=0;
			float dt = 1f / 20f;
			Vec3d pos = scanner.getPos();
			Vec3d tpos = target.getPos().add(0, target.getHeight() * 0.6, 0);
			Vec3d toTarget = tpos.subtract(pos);
			double dist = toTarget.length();
			if (dist < 1e-3) return;
			Vec3d radial = toTarget.multiply(1.0 / dist);

			// Sidle: a slow orbit around the target plus a standoff correction.
			scanner.orbitPhase += 0.9 * dt;
			Vec3d right = com.terminaldetector.drmd.flight.ShipAttitude.levelRightOf(radial);
			Vec3d up = com.terminaldetector.drmd.flight.ShipAttitude.levelUpOf(radial);
			Vec3d tangent = right.multiply(Math.cos(scanner.orbitPhase))
					.add(up.multiply(Math.sin(scanner.orbitPhase) * 0.45));
			double standoffError = MathHelper.clamp((dist - STANDOFF) / STANDOFF, -1.0, 1.0);
			Vec3d desire = tangent.multiply(0.85).add(radial.multiply(standoffError * 1.4));
			if (desire.lengthSquared() < 1e-6) desire = radial;
			desire = desire.normalize();

			double speed = 0.42;
			scanner.setVelocity(scanner.flightRoute.steerFlyer(scanner.getVelocity().multiply(0.72).add(desire.multiply(speed * 0.28)),tpos,true));
			scanner.velocityModified = true;

			// Nose tracks the target; bank comes from the lateral part of the steering demand.
			FlightAttitude.steer(scanner, radial, 8f, dt);
			float bank = FlightAttitude.bankTarget(radial, desire, 40f);
			scanner.setFlightRoll(FlightAttitude.approachAngle(scanner.getFlightRoll(), bank, 5f, dt));

			if (dist < 42) {
				scanner.advanceFire(target, dt);
			}
		}
	}

	/** Idle drift so an unaware scanner still reads as a patrolling machine. */
	private static class ScannerPatrolGoal extends Goal {
		private final ScannerEntity scanner;
		private Vec3d waypoint;
		private int repathTimer;

		ScannerPatrolGoal(ScannerEntity scanner) {
			this.scanner = scanner;
			setControls(EnumSet.of(Control.MOVE, Control.LOOK));
		}

        @Override public void stop() { scanner.flightRoute.stop(); }

		@Override
		public boolean canStart() {
			return scanner.getTarget() == null;
		}

		@Override
		public void tick() {
			float dt = 1f / 20f;
			var remembered = scanner.contact.patrolPoint(scanner.getWorld().getTime());
			if (remembered != null) {
				waypoint = null;
				scanner.investigate(remembered);
				return;
			}
			if (waypoint == null || --repathTimer <= 0 || scanner.getPos().squaredDistanceTo(waypoint) < 4) {
				waypoint = scanner.getPos().add(
						(scanner.getRandom().nextDouble() - 0.5) * 24,
						(scanner.getRandom().nextDouble() - 0.5) * 10,
						(scanner.getRandom().nextDouble() - 0.5) * 24);
				repathTimer = 100;
			}
			Vec3d dir = waypoint.subtract(scanner.getPos());
			if (dir.lengthSquared() < 1e-6) return;
			dir = dir.normalize();
			scanner.setVelocity(scanner.flightRoute.steerFlyer(scanner.getVelocity().multiply(0.85).add(dir.multiply(0.045)),waypoint,false));
			scanner.velocityModified = true;
			FlightAttitude.steer(scanner, dir, 4f, dt);
			scanner.setFlightRoll(FlightAttitude.approachAngle(scanner.getFlightRoll(), 0f, 3f, dt));
		}
	}
}
