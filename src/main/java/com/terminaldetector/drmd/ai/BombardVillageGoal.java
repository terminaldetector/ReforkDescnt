package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.DroneEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

import java.util.ArrayList;
import java.util.EnumSet;

/** Overhead attack runs use the same projectile, energy and target cadence as ordinary drone fire.
 * A village run must never fan out into dozens of burning vanilla TNT explosions. */
public final class BombardVillageGoal extends Goal {
	private final DroneEntity drone;
	private LivingEntity focus;
	private long nextRun;
	private long portalFrame;

	public BombardVillageGoal(DroneEntity drone) {
		this.drone = drone;
		this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
	}

	private boolean canRaid() {
		return drone.canOperate() && drone.getRole().villageBomber && !(drone.getTarget() instanceof PlayerEntity)
				&& drone.getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
	}

	@Override
	public boolean canStart() {
		if (!(drone.getWorld() instanceof ServerWorld world) || world.getTime() < nextRun || !canRaid()) return false;
		var target = drone.getTarget();
		if (target != null && !settlementTarget(target)) return false;
		// Don't scan an empty neighbourhood on every goal admission.
		nextRun = world.getTime() + 40;
		portalFrame = drone.portalFrameRevision();
		focus = target != null ? target : findVillageFocus(world);
		return focus != null;
	}

	@Override
	public boolean shouldContinue() {
		return focus != null && drone.portalFrameRevision() == portalFrame && canRaid()
				&& settlementTarget(focus) && drone.squaredDistanceTo(focus) <= 128 * 128;
	}

	@Override
	public void stop() {
		focus = null;
	}

	@Override
	public void tick() {
		if (!shouldContinue()) return;
		Vec3d aim = focus.getBoundingBox().getCenter();
		Vec3d pos = drone.getPos();
		Vec3d to = aim.add(0, 18, 0).subtract(pos);
		Vec3d desire = to.normalize().add(DroneSwarmAi.compute(drone, focus).multiply(0.55)).normalize();

		double maxSpd = DescentMod.su(drone.getRole().speed) * 0.85 * drone.thrustFactor();
		drone.setVelocity(desire.multiply(maxSpd / 20.0));
		drone.velocityModified = true;
		FlightAttitude.steer(drone, drone.getVelocity(), 7f, 1f / 20f);

		if (to.x * to.x + to.z * to.z < 14 * 14 && pos.y > aim.y + 10) {
			boolean launched = DroneSquadCoordinator.attack(drone, focus);
			nextRun = drone.getWorld().getTime() + (launched ? 160 : 20);
			focus = null;
		}
	}

	private boolean settlementTarget(LivingEntity actor) {
		return (actor instanceof VillagerEntity || actor instanceof IronGolemEntity)
				&& DroneSquadCoordinator.hostileContact(drone, actor) && drone.canTarget(actor);
	}

	private LivingEntity findVillageFocus(ServerWorld world) {
		var nearby = new ArrayList<LivingEntity>(12);
		world.collectEntitiesByType(TypeFilter.instanceOf(LivingEntity.class),
				drone.getBoundingBox().expand(96, 48, 96), this::settlementTarget, nearby, 12);
		return nearby.isEmpty() ? null : nearby.get(drone.getRandom().nextInt(nearby.size()));
	}
}
