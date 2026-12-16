package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.energy.EnergySystem;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 6DOF flight integrator — port of d6_core.lua CFG + spool + FA + idle gravity + dash + grapple.
 * Source units are scaled via DescentMod.UNIT_SCALE for Minecraft playability.
 */
public final class FlightSystem {
	public static final float INERTIA = 0.968f;
	public static final float BRAKE_MULT = 0.020f;
	public static final float SPOOL_UP = 15f;
	public static final float SPOOL_DOWN = 4f;
	public static final float STRAFE_MULT = 0.72f;
	public static final float VERT_MULT = 0.65f;
	public static final float IDLE_GRAV_SEC = 45f;
	public static final float IDLE_GRAV_RAMP = 5f;
	public static final float MICRO_GRAV = 20f;
	public static final float DASH_VEL = 3200f;
	public static final float DASH_DUR = 0.18f;
	/** No flat cooldown by design — EnergySystem.DASH_COST is the only thing rate-limiting dash. */
	public static final float DASH_CD = 0f;
	public static final float HOOK_DIST = 2500f;
	public static final float HOOK_PULL = 3800f;
	public static final float ROLL_ACCEL = 220f;
	public static final float ROLL_DRAG = 4.5f;

	/** Client-side input snapshot synced each tick while flying. */
	public static final class InputState {
		public float forward, strafe, vertical, roll;
		public boolean dash, hook, alwaysRunToggle;
		/** Descent afterburner — held (not toggled). Drives cruise when stick is idle. */
		public boolean afterburner;
        // The pilot sends an unchanged stick every four ticks. A stalled
        // client must not keep consuming boost or accelerate indefinitely.
        private int updated;
        private boolean live;
        public void receive(int tick, float f, float s, float v, float r, boolean boost, boolean pulse) {
            forward = axis(f);
            strafe = axis(s);
            vertical = axis(v);
            roll = axis(r);
            afterburner = boost;
            dash |= pulse;
            updated = tick;
            live = true;
        }
        void expire(int tick) {
            if (live && (tick - updated >= 20 || tick - updated < 0)) {
                forward = strafe = vertical = roll = 0;
                dash = hook = afterburner = live = false;
            }
        }
	}

	public record Steering(float forward, float strafe, float vertical, float roll, boolean afterburner,
			Vec3d look, Vec3d up, boolean hasAttitude) {}

	private static final java.util.Map<java.util.UUID, InputState> INPUTS = new java.util.concurrent.ConcurrentHashMap<>();

	private FlightSystem() {}

	public static InputState input(PlayerEntity player) {
		var state = INPUTS.computeIfAbsent(player.getUuid(), id -> new InputState());
        if (player instanceof ServerPlayerEntity serverPlayer)
            state.expire(serverPlayer.getServerWorld().getServer().getTicks());
        return state;
	}

	public static void clearInput(java.util.UUID id) {
		INPUTS.remove(id);
	}

	public static Steering captureSteering(ServerPlayerEntity player) {
		var current = input(player);
		var data = DescentPlayerData.get(player);
		return new Steering(axis(current.forward), axis(current.strafe), axis(current.vertical), axis(current.roll),
				current.afterburner, data.shipForward(player), data.shipUp(player), data.hasShipAttitude());
	}

	private static float axis(float value) {
		return Float.isFinite(value) ? MathHelper.clamp(value, -1, 1) : 0;
	}

	public static void tick(ServerPlayerEntity player, DescentPlayerData data) {
		tick(player, data, null);
	}

	public static void tick(ServerPlayerEntity player, DescentPlayerData data, Steering steering) {
		// Spectators own their own movement entirely — hijacking travel there strands them.
		if (player.isSpectator() || !player.isAlive()) {
            forceDisable(player, data);
            return;
        }
		float dt = FlightMotionStep.DT;
		InputState in = input(player);
		float forward = steering == null ? in.forward : steering.forward();
		float strafe = steering == null ? in.strafe : steering.strafe();
		float vertical = steering == null ? in.vertical : steering.vertical();
		float rollInput = steering == null ? in.roll : steering.roll();
		boolean requestedAfterburner = steering == null ? in.afterburner : steering.afterburner();

		// Ship-owned stats when piloting a Pyro GX, pilot-owned (pilotless free-6DoF) fallback
		// otherwise — the ship carries no independent physics of its own (see PyroShipEntity.tick),
		// only these four inputs to the same integrator below.
		PyroShipEntity ship = player.getVehicle() instanceof PyroShipEntity ps ? ps : null;
		// Remember explicit vehicles for diagnostics and later player interaction.
		if (ship != null && !ship.getBlockPos().equals(data.getLastShipPos())) {
			data.setLastShip(ship.getUuid(), ship.getBlockPos());
		}
		float effAccel = ship != null ? ship.getAccel() : data.getAccel();
		float effDrag = ship != null ? ship.getDrag() : data.getDrag();
		float effMaxSpeed = ship != null ? ship.getMaxSpeed() : data.getMaxSpeed();
		int effAbTier = ship != null ? ship.getAfterburnerTier() : data.getAfterburnerTier();

		// Creative double-tap space re-arms flying; that path shreds 6DoF (Y*0.6 + flySpeed outside
		// travel). Keep allowFlying so H-off restores creative build flight. Client also clears
		// flying at tickMovement HEAD (ClientPlayerEntityMixin).
		if (player.getAbilities().flying) {
			player.getAbilities().flying = false;
			player.sendAbilitiesUpdate();
		}

		if (data.getDashCooldown() > 0) data.setDashCooldown(data.getDashCooldown() - dt);
		if (data.getDashTimer() > 0) data.setDashTimer(data.getDashTimer() - dt);

		boolean hasInput = Math.abs(forward) > 0.01f || Math.abs(strafe) > 0.01f
				|| Math.abs(vertical) > 0.01f || Math.abs(rollInput) > 0.01f
				|| in.dash || player.handSwinging;

		// A pilot reading the map must not start falling after the idle timeout.
		boolean subspace = com.terminaldetector.drmd.world.subspace.SubspaceSystem.insideOrigin(player) != null;
		if (subspace || hasInput) {
			data.setIdleTimer(0f);
			data.setGravityFactor(0f);
		} else {
			data.setIdleTimer(data.getIdleTimer() + dt);
			if (data.getIdleTimer() >= IDLE_GRAV_SEC) {
				float t = Math.min(1f, (data.getIdleTimer() - IDLE_GRAV_SEC) / IDLE_GRAV_RAMP);
				data.setGravityFactor(t);
			}
		}

		// Descent afterburner cruise: hold R → burn energy (tier cost), boost, idle nose thrust.
		// abTier is 0 when piloting a ship with an empty propulsion slot — no module, no burn at
		// all, not just a weaker one (see PyroShipEntity.getAfterburnerTier's own javadoc).
		int abTier = effAbTier;
		boolean afterburner = requestedAfterburner && abTier > 0;
		if (afterburner) {
			if (!EnergySystem.tryConsume(data, "engines", AfterburnerTiers.costPerSec(abTier) * dt)) {
				afterburner = false;
				// Reject this step, not the whole held input until the next heartbeat.
				// Every queued native command still pays the full server-side energy cost.
				if (steering == null) in.afterburner = false;
			}
		}
		data.setAlwaysRun(afterburner);
		float pilotForward = forward; // Exclude the idle afterburner cruise from shaft commands.
		if (afterburner && Math.abs(forward) < 0.01f
				&& Math.abs(strafe) < 0.01f && Math.abs(vertical) < 0.01f) {
			// Corridor cruise — afterburner alone pushes forward like original Descent.
			forward = 1f;
			if (steering == null) in.forward = 1f;
		}

		// Roll rate (client applies local roll into synced ship attitude)
		float rollVel = data.getRollVel() + rollInput * ROLL_ACCEL * dt;
		rollVel *= Math.pow(MathHelper.clamp(1f - ROLL_DRAG * dt, 0f, 1f), 1);
		data.setRollVel(rollVel);
		if (!(steering == null ? data.hasShipAttitude() : steering.hasAttitude())) {
			float roll = data.getRoll() + rollVel * dt;
			while (roll > 180f) roll -= 360f;
			while (roll < -180f) roll += 360f;
			data.setRoll(roll);
		}

		Vec3d look = steering == null ? data.shipForward(player) : steering.look();
		Vec3d rolledUp = steering == null ? data.shipUp(player) : steering.up();
		Vec3d rolledRight = look.crossProduct(rolledUp);
		if (rolledRight.lengthSquared() < 1e-8) {
			rolledRight = new Vec3d(1, 0, 0);
			rolledUp = rolledRight.crossProduct(look).normalize();
		} else {
			rolledRight = rolledRight.normalize();
		}

		boolean thrusting = Math.abs(forward) > 0.01f || Math.abs(strafe) > 0.01f || Math.abs(vertical) > 0.01f;
		if (thrusting && player.getServer().getTicks() % 4 == 0) {
			com.terminaldetector.drmd.world.smoke.SmokeSystem.emit(player.getServerWorld(),
					player.getPos().subtract(look.multiply(0.8)),
					com.terminaldetector.drmd.world.smoke.SmokeSystem.Source.ENGINE,
					afterburner ? 0.7f : 0.4f, afterburner ? 0.4f : 0.25f, afterburner ? 28 : 18);
		}
		float spool = FlightMotionStep.spool(data.getThrustSpool(), thrusting);
		data.setThrustSpool(spool);

		float engAlloc = data.getAllocEngines();
		float accelMult = afterburner ? AfterburnerTiers.accelMult(abTier, engAlloc) : 1f;
		float speedMult = afterburner ? AfterburnerTiers.speedMult(abTier, engAlloc) : 1f;

		// Atmospheric bands: thin air / near-space / End vacuum → less drag, more thrust
		Vec3d ambient = subspace ? Vec3d.ZERO : FlightEnvironment.ambientPull(player.getWorld(), player.getPos());
		boolean endVacuum = ambient.lengthSquared() == 0;
		var environment=FlightEnvironment.resolve(player.getWorld(),player.getPos(),accelMult,speedMult,effDrag);
		accelMult=environment.accelerationMultiplier();
		speedMult=environment.speedMultiplier();
		boolean psychedelicVoid = com.terminaldetector.drmd.world.DescentWorldState
				.get(player.getServerWorld()).isPsychedelic();
		if (endVacuum || psychedelicVoid) {
			// No idle gravity sink in End / orbital / psychedelic void — thrusters only
			data.setGravityFactor(0f);
		}

		Vec3d wish = FlightMotionStep.thrust(look, rolledRight, rolledUp, forward, strafe,
				vertical, effAccel, accelMult, spool);
		Vec3d vel = data.getFlightVelocity().add(wish);

		// Micro gravity + idle gravity — NEVER from station torches while piloting Pyro GX
		boolean onPyro = ship != null;
		var field = onPyro || endVacuum ? null : GravityFields.sample(player.getWorld(), player.getPos());
		Vec3d impulse = FlightEnvironment.pilotImpulse(ambient, field, onPyro, DescentMod.su(MICRO_GRAV),
				DescentMod.su(data.getGravity()), data.getGravityFactor(), dt);
		Vec3d lunarImpulse = subspace ? Vec3d.ZERO : FlightEnvironment.lunarImpulse(player.getWorld(), player.getPos(), dt);
		// The navigation frame follows the field, without steering or rolling the ship.
		Vec3d down = field != null ? field.downDir() : endVacuum ? lunarImpulse : ambient;
		com.terminaldetector.drmd.world.LocalOrientation.setUp(player.getUuid(), down.normalize().negate());
		if (impulse != Vec3d.ZERO) vel = vel.add(impulse);
		if (!subspace) {
			if (lunarImpulse != Vec3d.ZERO) vel = vel.add(lunarImpulse);
			Vec3d wind = FlightEnvironment.windImpulse(player.getWorld(), player.getPos(), vel, dt);
			if (wind != Vec3d.ZERO) vel = vel.add(wind);
		}

		// Dash
		if (in.dash && data.getDashCooldown() <= 0 && EnergySystem.tryConsume(data, "engines", EnergySystem.DASH_COST)) {
			Vec3d dashDir = wish.lengthSquared() > 1e-6 ? wish.normalize() : look;
			vel = vel.add(dashDir.multiply(DescentMod.su(DASH_VEL)));
			data.setDashCooldown(DASH_CD);
			data.setDashTimer(DASH_DUR);
			in.dash = false;
		}

		// Grapple / hook
		if (in.hook) {
			in.hook = false;
			if (data.hookAnchor() == null) data.setHookAnchor(GrappleAnchor.acquire(player, look, data.portalEpoch()));
		}

		var anchor = data.hookAnchor();
		if (anchor != null) {
			// The current hull pose and contact must be resolved before both range and force.
			var grip = anchor.refresh(player, data.portalEpoch());
			if (grip != null) {
				Vec3d to = grip.point().subtract(player.getPos());
				double dist = to.length();
				if (dist < DescentMod.su(55) || dist > DescentMod.su(HOOK_DIST) * 1.2) grip = null;
				else vel = vel.add(to.normalize().multiply(DescentMod.su(HOOK_PULL) * dt));
			}
			if (grip != anchor) data.setHookAnchor(grip);
		}

		double maxSpd = DescentMod.su(effMaxSpeed) * speedMult;
		vel = FlightMotionStep.dampAndLimit(vel, environment.dragCoefficient(),
				data.isFlightAssist() && !thrusting, maxSpd);
		if (afterburner && steering != null && anchor == null && data.getDashTimer() <= 0) {
			int shaft = ShaftTransit.direction(pilotForward, strafe, vertical, look.y, rolledUp.y);
			if (shaft != 0) vel = ShaftTransit.apply(player, data.getFlightVelocity(), vel, maxSpd, shaft);
		}

		data.setFlightVelocity(vel);

		// Apply to player — disable vanilla gravity while 6DOF on.
		//
		// The integrator above runs in blocks per SECOND (Source velocities are per-second), so the
		// hand-off to Minecraft has to divide by the tick rate. Feeding blocks/s straight into
		// setVelocity is what made the hull cap out at 27 blocks/tick — 550 m/s, outrunning chunk
		// loading and every collision sweep in the game.
		player.setNoGravity(true);
		player.setVelocity(vel.multiply(1.0 / DescentMod.TICKS_PER_SECOND));
        // Native flight sends the post-contact command result. The occupied glider
        // tracks its own velocity. Don't force a second, pre-contact push to that
        // same pilot, or clear an existing flag from another physics system.
        if (steering == null && !(player.getVehicle() instanceof PyroShipEntity)) player.velocityModified = true;
		player.fallDistance = 0f;

        if (steering == null && data.isEnabled() && !player.hasVehicle() && !player.isSleeping()
                && player.networkHandler instanceof com.terminaldetector.drmd.world.contraption.boarding.BoardingConnection connection) {
            connection.drmd$freeFlightStep();
        }

		// Travel already resolved the previous sweep. Its collision flags must
		// not cancel this tick's steering away from the wall.

		// Half-rate sync while flying — every-tick SyncPayload was a hitch source during rolls.
		if ((player.age & 1) == 0) {
			ModNetworking.syncPlayer(player, data);
		}
	}

	public static void disable(ServerPlayerEntity player, DescentPlayerData data) {
        disable(player,data,true);
    }

    /** Lifecycle cleanup must not be vetoed by a mounted actor's ordinary exit geometry.
     * Disconnect/death/authoritative relocation already own the subsequent native position. */
    public static void forceDisable(ServerPlayerEntity player,DescentPlayerData data){
        disable(player,data,false);
    }

    private static void disable(ServerPlayerEntity player,DescentPlayerData data,boolean ordinaryExit){
		DiagTrace.record("flight", "6DoF off for " + player.getGameProfile().getName()
				+ (player.hasVehicle() ? " while riding " + player.getVehicle().getType() : ""));
        // A native upright exit needs its own loaded clearance even when no foot field is
        // active. Decide before severing links or clearing authority; a refused exit preserves
        // the current pilot instead of publishing an embedded standing body.
        PyroShipEntity exitHull=player.getVehicle() instanceof PyroShipEntity hull?hull:null;
        Vec3d approvedExit=null;
        if(ordinaryExit&&exitHull!=null&&player.isAlive()&&!player.isSpectator()
            &&!com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player)){
            var plan=com.terminaldetector.drmd.world.gravity.GravityMount.uprightDismountPosition(player,exitHull);
            if(plan.isEmpty())return;
            approvedExit=plan.get();
        }
        boolean canLand = ordinaryExit && data.isEnabled() && exitHull == null
                && !com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player);
        Vec3d flightVelocity = data.getFlightVelocity();
        // Clear authority before dismount: the passenger callback must observe an explicit stop,
        // rather than re-enabling free flight while H is trying to turn it off.
        data.setEnabled(false);
        com.terminaldetector.drmd.world.contraption.boarding.FlightBodySystem.discontinuity(player);
        if(exitHull!=null){
            if(approvedExit!=null)exitHull.dismountAt(player,approvedExit);
            else player.stopRiding(); // existing death/spectator/local-foot owner paths
        }
        clearInput(player.getUuid());
        data.setThrustSpool(0); data.setIdleTimer(0); data.setGravityFactor(0);
        data.setDashTimer(0); data.setDashCooldown(0);
        player.setVelocity(Vec3d.ZERO); player.velocityModified=true; player.fallDistance=0;
        if (!player.isAlive() || player.isSpectator()
                || com.terminaldetector.drmd.world.gravity.FootGravitySystem.releaseSafely(player)) {
            com.terminaldetector.drmd.world.gravity.FootGravitySystem.clear(player.getUuid());
            com.terminaldetector.drmd.world.LocalOrientation.setUp(player.getUuid(),new Vec3d(0,1,0));
            player.setNoGravity(false);
        }
        player.calculateDimensions();
        data.clearShipAttitude();
		data.setRoll(0);
		data.setRollVel(0);
		data.setFlightVelocity(Vec3d.ZERO);
		data.setHookAnchor(null);
		// Foot gravity may immediately reclaim noGravity; default to vanilla until then
		if (!com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player.getUuid())) {
			player.setNoGravity(false);
		}
		// Restore creative fly permission so H-off can build again.
		if (player.getAbilities().creativeMode && !player.getAbilities().allowFlying) {
			player.getAbilities().allowFlying = true;
			player.sendAbilitiesUpdate();
		}
		ModNetworking.syncPlayer(player, data);
        if(canLand) BoardingSystem.land(player,flightVelocity);
	}

	public static void toggle(ServerPlayerEntity player) {
		DescentPlayerData data = DescentPlayerData.get(player);
		if (data.isEnabled()) {
			disable(player, data);
            if(data.isEnabled() || BoardingSystem.drives(player))return; // refused exit or direct deck handover
			// Re-enter foot gravity if standing in a torch/generator field
			com.terminaldetector.drmd.world.gravity.FootGravitySystem.adoptAt(player, player.getPos());
			com.terminaldetector.drmd.world.gravity.FootGravitySystem.tick(player);
		} else {
			enable(player, data);
		}
	}

	/** Force 6DoF on and sync — join path / /d6 / void ending. */
	public static void enable(ServerPlayerEntity player, DescentPlayerData data) {
        // Native 6DoF controls the player. A physical hull is an explicit optional vehicle;
        // toggling H or reconnecting must not manufacture another entity under the player.
        enableFreeFlight(player, data);
	}

	/** Explicit dismount alias: enabling flight never summons or remounts a hull. */
	public static void enableWithoutMount(ServerPlayerEntity player, DescentPlayerData data) {
		enableFreeFlight(player, data);
	}

    /** A free pilot may resume flight, but never take control back from a seat or a deck. */
    public static boolean hasFreeControls(ServerPlayerEntity player, DescentPlayerData data) {
        return player.isAlive() && !player.hasVehicle() && !player.hasPassengers()
                && !player.isSleeping() && !player.isFallFlying() && !data.isGliderParked()
                && !BoardingSystem.drives(player)
                && !com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(player)
                && !com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player);
    }

    public static void ensureLunarFlight(ServerPlayerEntity player, DescentPlayerData data) {
        if (data.isEnabled() || !player.isAlive() || player.isSpectator() || player.hasVehicle()
                || !MoonGravity.inFlightZone(player.getWorld(), player.getPos())
                || BoardingSystem.drives(player) || com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(player)
                || com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player)
                || GravityFields.sample(player.getWorld(), player.getPos()) != null) return;
        // Transfer free momentum once. A vanilla fall inherited below the Moon is not a flight command.
        Vec3d v = player.getVelocity().multiply(DescentMod.TICKS_PER_SECOND);
        if (v.y < 0 && player.getY() < com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile.MOON_BASE_Y)
            v = new Vec3d(v.x, 0, v.z);
        data.setFlightVelocity(v);
        player.fallDistance = 0;
        enableWithoutMount(player, data);
    }

    private static void enableFreeFlight(ServerPlayerEntity player, DescentPlayerData data) {
        if(!player.isAlive() || player.isSpectator()) return;
		DiagTrace.record("flight", "6DoF on for " + player.getGameProfile().getName() + " (free flight)");
        if(!com.terminaldetector.drmd.world.gravity.FootGravitySystem.releaseSafely(player))return;
        if(!data.isEnabled()) {
            BoardingSystem.takeOff(player, data);
            clearInput(player.getUuid());
            com.terminaldetector.drmd.world.LocalOrientation.setUp(player.getUuid(),new Vec3d(0,1,0));
        }
        player.calculateDimensions();
        data.setEnabled(true);
		data.ensureInit();
		boolean dirty = false;
		if (player.getAbilities().flying) {
			player.getAbilities().flying = false;
			dirty = true;
		}
		// Hard-block creative double-tap while armed — client mixin mirrors this each tick.
		if (player.getAbilities().allowFlying) {
			player.getAbilities().allowFlying = false;
			dirty = true;
		}
		if (dirty) player.sendAbilitiesUpdate();
		player.setNoGravity(true);
		ModNetworking.syncPlayer(player, data);
	}

	public static void tryDash(ServerPlayerEntity player) {
		input(player).dash = true;
	}

	public static void toggleHook(ServerPlayerEntity player) {
		DescentPlayerData data = DescentPlayerData.get(player);
		if (data.hookAnchor() != null) {
			data.setHookAnchor(null);
		} else {
			input(player).hook = true;
		}
	}
}
