package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Assignment;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.EnumSet;
import java.util.UUID;

/**
 * Combat motion with GMod role styles (pressure / flank / standoff / support / anchor)
 * plus Reynolds swarm blend from {@link DroneSwarmAi}.
 */
public final class DroneAi {
	public enum Phase { ORBIT, RUN, BREAK }

	public static class CombatGoal extends Goal {
		/**
		 * Hull fraction below which every style drops what it was doing and runs.
		 *
		 * <p>From Descent's own AI: {@code do_ai_robot_hit} snaps a hit {@code AIM_STILL} robot
		 * straight to chasing, and separately, every per-type behaviour table routes a robot that is
		 * losing to {@code AIM_HIDE} — nothing in the canon keeps fighting once it is clearly losing.
		 * Our roles carry no static "this type hides" flag the way a Descent robot's behaviour byte
		 * does, so hull fraction stands in for it: it is the number this AI already tracks, and it
		 * means the same thing — this fight is going badly for you.
		 */
		private static final float FLEE_HEALTH_FRACTION = 0.22f;

		private final DroneEntity drone;
        private final DroneNavigation navigation;
        private UUID supportPatient;
        private DroneRecovery recovery;
        private long supportScanAt,supportPortalFrame;
        private net.minecraft.world.World supportWorld;

		public CombatGoal(DroneEntity drone) {
			this.drone = drone;
            this.navigation=new DroneNavigation(drone);
			this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
		}

        private LivingEntity lastSteeringTarget;
        private long lastSteeringTick, lastSteeringFrame;

        @Override public void stop() {
            navigation.stop();
            supportPatient = null;
            supportScanAt = 0;
            if(recovery!=null)recovery.reset(drone.getWorld().getTime());
            lastSteeringTarget = null;
            super.stop();
        }
        @Override public boolean shouldRunEveryTick(){return drone.continuousFlightSteering();}

		@Override
		public boolean canStart() {
			return drone.ufoEscort()!=null || com.terminaldetector.drmd.world.threat.SurvivalThreatDirector.retreatFrom(drone)!=null
                || drone.getTarget() != null && drone.getTarget().isAlive()
					&& HostileEnvironment.isHostileTarget(drone, drone.getTarget()) || quietSupportAvailable();
		}

		@Override
		public boolean shouldContinue() {
			LivingEntity t = drone.getTarget();
			return drone.ufoEscort()!=null || com.terminaldetector.drmd.world.threat.SurvivalThreatDirector.retreatFrom(drone)!=null
                || t != null && t.isAlive() && HostileEnvironment.isHostileTarget(drone, t) || quietSupportAvailable();
		}

        private boolean quietSupportAvailable(){
            if(drone.getRole()!=AiRole.SUPPORT||drone.getHealth()/Math.max(1f,drone.getMaxHealth())<FLEE_HEALTH_FRACTION)return false;
            if(supportPatient()!=null)return true;
            if(recovery==null)recovery=new DroneRecovery();
            return recovery.available(drone);
        }
        /** One UUID and a five-tick rescan on the existing bounded swarm index; never an enemy lock. */
        private DroneEntity supportPatient(){
            if(drone.getRole()!=AiRole.SUPPORT||!drone.canOperate()||drone.isAiDisabled()||!(drone.getWorld() instanceof net.minecraft.server.world.ServerWorld world)
                ||!world.getServer().isOnThread()||world.getEntity(drone.getUuid())!=drone||!drone.isAlive()||drone.isRemoved())return null;
            long now=world.getTime();
            if(supportWorld!=world||supportPortalFrame!=drone.portalFrameRevision()||now<supportScanAt-5){
                if(recovery!=null)recovery.reset(now);
                supportWorld=world;supportPortalFrame=drone.portalFrameRevision();supportPatient=null;supportScanAt=now;}
            var entity=supportPatient==null?null:world.getEntity(supportPatient);
            var escort=drone.ufoEscort();
            double range=escort==null?DescentMod.su(500):Assignment.SERVICE_RANGE;
            DroneEntity patient=entity instanceof DroneEntity ally&&DroneSwarmAi.validSupportAlly(drone,ally,range)
                &&(escort==null||escort.mayService(ally))
                &&(ally.serviceCondition(drone)<.85f||escort!=null&&drone.serviceStock()>0
                    &&ally.moduleState()!=0&&drone.squaredDistanceTo(ally)<36)?ally:null;
            // Finish the current strip at contact. Otherwise the dispatch threshold
            // strands the final 6/48 damage points on an already docked machine.
            if(escort!=null&&patient!=null&&patient.moduleState()!=0&&drone.serviceStock()>0
                &&drone.squaredDistanceTo(patient)<36)return patient;
            if(patient==null)supportPatient=null;
            if(now<supportScanAt)return patient;
            supportScanAt=now+5;patient=escort==null?DroneSwarmAi.mostDamagedAlly(drone,range):escort.injuredWingman(drone,range);
            if(patient==null||patient.serviceCondition(drone)>=.85f
                ||escort!=null&&!DroneSwarmAi.validSupportAlly(drone,patient,range)){supportPatient=null;return null;}
            supportPatient=patient.getUuid();return patient;
        }

		@Override
		public void tick() {
            var retiringFrom=com.terminaldetector.drmd.world.threat.SurvivalThreatDirector.retreatFrom(drone);
            if(retiringFrom!=null){
                drone.setTarget(null);tickFlee(drone.getPos(),retiringFrom,1f/20f);return;
            }
			LivingEntity target = drone.getTarget();
			var escort = drone.ufoEscort();
            // Approach only an active technician with material for this repair.
            if(escort!=null&&(drone.moduleState()!=0||drone.getHealth()<drone.getMaxHealth()*.5f)){
                var tender=escort.requestService(drone);
                if(tender!=null&&DroneSwarmAi.validSupportAlly(drone,tender,
                        Assignment.SERVICE_RANGE)){
                    drone.setTarget(null);
                    tickEscortStation(rendezvous(tender));
                    return;
                }
            }
			if (escort != null && !escort.engages(drone, target)) {
				if (target != null) drone.setTarget(null);
				if (!escort.canSupport(drone) || !quietSupportAvailable()) {
					tickEscortStation(escort.flightStation(drone));
					return;
				}
				target = null;
			}
			if (target == null) {
                if(quietSupportAvailable()){drone.addPhaseTimer(1f/20f);tickSupport(drone.getPos(),null,Vec3d.ZERO,Double.POSITIVE_INFINITY,null,1f/20f);}
                return;
            }
			// Drop ally locks (e.g. revenge misfires).
			if (!HostileEnvironment.isHostileTarget(drone, target)) {
				drone.setTarget(null);
				return;
			}
			float dt = 1f / 20f;
			drone.addPhaseTimer(dt);

			Vec3d pos = drone.getPos();
			Vec3d tpos = target.getPos().add(0, target.getHeight() * 0.5, 0);
			Vec3d toTarget = tpos.subtract(pos);
			double dist = toTarget.length();
			String style = drone.getRole().ai;

			// Checked before style dispatch, including support: a support drone at critical hull has
			// nothing left to spend healing others with, and needs the same out everyone else gets.
			if (drone.getHealth() / Math.max(1f, drone.getMaxHealth()) < FLEE_HEALTH_FRACTION) {
				tickFlee(pos, tpos, dt);
				return;
			}

			// Support: peel off to heal the most damaged flock-mate instead of dogfighting.
			if ("support".equals(style)) {
				tickSupport(pos, tpos, toTarget, dist, target, dt);
				return;
			}

			double preferred = preferredRange(style);
			Phase phase = drone.getPhase();
			if (phase == Phase.ORBIT && drone.getPhaseTimer() > 3f) drone.setPhase(Phase.RUN);
			else if (phase == Phase.RUN && drone.getPhaseTimer() > 1.5f) drone.setPhase(Phase.BREAK);
			else if (phase == Phase.BREAK && drone.getPhaseTimer() > 1.2f) drone.setPhase(Phase.ORBIT);

            double fireRange = "standoff".equals(style) ? DescentMod.su(2800) : DescentMod.su(2000);
            long now = drone.getWorld().getTime();
            long frame = drone.portalFrameRevision();
            if (lastSteeringTarget == target && lastSteeringFrame == frame && !navigation.hasRouteWork()
                    && DroneFlightDetail.mayCoast(drone, target, fireRange, now - lastSteeringTick)) {
                drone.countCoastingUpdate();
                return;
            }
            lastSteeringTarget = target;
            lastSteeringTick = now;
            lastSteeringFrame = frame;
            drone.countSteeringUpdate();
			Vec3d desire = styleDesire(style, pos, tpos, toTarget, dist, preferred);
			// Role steering already owns target attraction; add flock forces without a second pursuit vector.
            Vec3d swarm = DroneSwarmAi.compute(drone, null);
			if (swarm.lengthSquared() > 1e-6) {
				desire = desire.add(swarm.multiply(1.15));
			}
			boolean withdrawing = drone.lunarWithdrawing(now);
            if (withdrawing) desire = pos.subtract(tpos);
            if (desire.lengthSquared() < 1e-6) desire = toTarget;
			desire = desire.normalize();
            boolean seekSight=!withdrawing && navigation.occluded(tpos);
            if(seekSight&&toTarget.lengthSquared()>1e-6)desire=toTarget.normalize();

			double maxSpd = DescentMod.su(drone.getRole().speed)*drone.thrustFactor();
			if ("standoff".equals(style)) maxSpd *= 0.9;
			if ("anchor".equals(style)) maxSpd *= 0.75;
            if (drone.lunarHolding(now)) maxSpd *= .15;
			Vec3d vel = navigation.steer(drone.steerFlightVelocity(desire.multiply(maxSpd / 20.0)),(withdrawing||!seekSight&&drone.getPhase()==Phase.BREAK)?pos.add(desire.multiply(16)):tpos,seekSight);
			drone.setVelocity(vel);
			drone.velocityModified = true;
			alignAttitude(drone, vel, desire, dt);

			if (dist < fireRange) {
				if(!drone.useMaterial(target))DroneSquadCoordinator.attack(drone, target);
			}
		}

        private Vec3d rendezvous(DroneEntity ally){
            var station=ally.physicsCentre().subtract(0,drone.getHeight()*.5,0);
            var towards=station.subtract(drone.getPos());
            if(towards.lengthSquared()<16&&FlightRouteSpace.clearSight(drone,drone.getEyePos(),ally.physicsCentre(),8)){
                // Park outside the ally's physical envelope, even while banking.
                double space=towards.length();
                if(space>1.e-5)station=station.subtract(towards.multiply(2.6/space));
                else station=station.add(0,2.6,0);
            }
            return station;
        }

		private void tickEscortStation(Vec3d station) {
			var delta = station.subtract(drone.getPos());
			var velocity = Vec3d.ZERO;
			if (delta.lengthSquared() > .25) {
				double speed = DescentMod.su(drone.getRole().speed)*drone.thrustFactor() / 20;
                double approach=drone.ufoEscort()==null?.25:.14;
				var desired = delta.normalize().multiply(Math.min(speed, delta.length() * approach));
				velocity = navigation.quietSupport(drone.steerFlightVelocity(desired), station);
				alignAttitude(drone, velocity, desired, 1f / 20);
            } else if(drone.ufoEscort()!=null&&drone.getVelocity().lengthSquared()>.0001){
                velocity=navigation.quietSupport(drone.steerFlightVelocity(Vec3d.ZERO),station);
			} else {
				navigation.stop();
			}
			drone.setVelocity(velocity);
			drone.velocityModified = true;
		}

		private double preferredRange(String style) {
			return switch (style) {
				case "flank" -> DescentMod.su(420);
				case "standoff" -> DescentMod.su(1100);
				case "anchor" -> DescentMod.su(280);
				default -> DescentMod.su(drone.getRole().speed > 500 ? 500 : 700);
			};
		}

		private Vec3d styleDesire(String style, Vec3d pos, Vec3d tpos, Vec3d toTarget,
								  double dist, double preferred) {
			Vec3d radial = toTarget.lengthSquared() > 1e-6 ? toTarget.normalize() : new Vec3d(0, 0, 1);
			return switch (style) {
				case "flank" -> {
					// Perpendicular approach — GMod flank: never dive the nose straight in.
					Vec3d upHint = Math.abs(radial.y) < 0.9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
					Vec3d side = radial.crossProduct(upHint);
					if (side.lengthSquared() < 1e-4) side = new Vec3d(1, 0, 0);
					side = side.normalize();
					if (((drone.getId() >> 1) & 1) == 0) side = side.multiply(-1);
					double radialErr = MathHelper.clamp((dist - preferred) / preferred, -1, 1);
					yield side.multiply(2.6).add(radial.multiply(radialErr * 1.4)).add(0, 0.25, 0);
				}
				case "standoff" -> {
					double radialErr = MathHelper.clamp((dist - preferred) / preferred, -1.2, 1.2);
					Vec3d upHint = Math.abs(radial.y) < 0.9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
					Vec3d tangent = radial.crossProduct(upHint).normalize();
					// Hold the ring; back off hard if the target closes.
					Vec3d hold = tangent.multiply(1.4).add(radial.multiply(radialErr * 2.2));
					if (dist < preferred * 0.55) hold = radial.multiply(-2.8).add(0, 0.8, 0);
					yield hold;
				}
				case "anchor" -> {
					// Slow pressure in — heavy elite / heavy.
					yield switch (drone.getPhase()) {
						case RUN, ORBIT -> radial.add(0, 0.15, 0);
						case BREAK -> pos.subtract(tpos).normalize().add(0, 0.4, 0);
					};
				}
				default -> switch (drone.getPhase()) {
					case ORBIT -> {
						Vec3d upHint = Math.abs(radial.y) < 0.9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
						Vec3d tangent = radial.crossProduct(upHint);
						if (tangent.lengthSquared() < 1e-4) tangent = new Vec3d(1, 0, 0);
						tangent = tangent.normalize();
						double radialErr = MathHelper.clamp((dist - preferred) / preferred, -1, 1);
						yield tangent.multiply(2.2).add(radial.multiply(radialErr));
					}
					case RUN -> radial.add(0, drone.getRandom().nextBoolean() ? 0.4 : -0.4, 0);
					case BREAK -> pos.subtract(tpos).normalize().add(0, 0.6, 0)
							.add(drone.getRotationVector().multiply(0.5));
				};
			};
		}

		private void tickSupport(Vec3d pos, Vec3d tpos, Vec3d toTarget, double dist,
								 LivingEntity target, float dt) {
            DroneEntity ally=supportPatient();
            if(ally!=null){
                if(pos.squaredDistanceTo(ally.getPos())<36
                    &&DroneSwarmAi.validSupportAlly(drone,ally,DescentMod.su(500))
                    &&FlightRouteSpace.clearSight(drone,drone.getEyePos(),ally.getBoundingBox().getCenter(),16)){
                    drone.service(ally);
                }
            }else if(target==null){
                if(recovery!=null&&recovery.available(drone))tickEscortStation(recovery.destination(drone));
                else navigation.stop();
                return;
            }
            if(drone.ufoEscort()!=null){
                tickEscortStation(ally!=null?rendezvous(ally):drone.ufoEscort().flightStation(drone));
            }else{
                Vec3d desire;
                if(ally!=null)desire=ally.getPos().subtract(pos).normalize();
                else {
                    desire=pos.subtract(tpos);
                    if(desire.lengthSquared()<1e-4)desire=new Vec3d(0,1,0);
                    desire=desire.normalize().add(DroneSwarmAi.compute(drone,null)).normalize();
                }
                double maxSpd=DescentMod.su(drone.getRole().speed)*drone.thrustFactor();
                var requested=drone.steerFlightVelocity(desire.multiply(maxSpd/20.0));
                var aim=ally!=null?ally.getBoundingBox().getCenter():pos.add(desire.multiply(16));
                drone.setVelocity(target==null?navigation.quietSupport(requested,aim):navigation.steer(requested,aim));
                drone.velocityModified=true;
                alignAttitude(drone,drone.getVelocity(),desire,dt);
            }
			// Support still snipes if something is already on them.
			if (target!=null&&dist < DescentMod.su(900) && drone.weaponRole().weaponDamage > 0) {
				DroneSquadCoordinator.attack(drone, target);
			}
		}

		/**
		 * Run, and run toward whatever breaks line of sight fastest — not just away from the threat.
		 *
		 * <p>A straight retreat away from the target is not what "hide" meant in the original: it is
		 * what makes the difference between a robot that reads as panicking in the open and one that
		 * reads as ducking behind something. No return fire either — one still shooting at you is not
		 * actually retreating.
		 */
		private void tickFlee(Vec3d pos, Vec3d tpos, float dt) {
			Vec3d away = pos.subtract(tpos);
			if (away.lengthSquared() < 1e-4) {
				away = new Vec3d(drone.getRandom().nextDouble() - 0.5, 0.2, drone.getRandom().nextDouble() - 0.5);
			}
			away = away.normalize();
			Vec3d desire = nearestCoverDirection(pos, away);
			// Fear beats the patrol speed a role cruises at — this is the one moment a drone is
			// trying to survive rather than hold a formation.
			double maxSpd = DescentMod.su(drone.getRole().speed) * 1.15 * (drone.ufoEscort()==null?1:drone.thrustFactor());
			Vec3d vel = navigation.steer(drone.steerFlightVelocity(desire.multiply(maxSpd / 20.0)),pos.add(desire.multiply(16)));
			drone.setVelocity(vel);
			drone.velocityModified = true;
			alignAttitude(drone, vel, desire, dt);
		}

		/**
		 * Five retreat directions test real material. Two flanking samples on each
		 * inclined lane can catch a rounded surface missed by the centre ray.
		 * The perpendicular basis includes both sides of a vertical retreat, as well as upper
		 * and lower cover in horizontal flight. Unknown space never substitutes for material.
		 */
		private Vec3d nearestCoverDirection(Vec3d pos, Vec3d away) {
			Vec3d upHint = Math.abs(away.y) < 0.9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
			Vec3d side = away.crossProduct(upHint);
			side = side.lengthSquared() > 1e-6 ? side.normalize() : new Vec3d(1, 0, 0);
			Vec3d rise=side.crossProduct(away).normalize();

			Vec3d best = away;
			double bestDist = Double.MAX_VALUE;
			double range = DescentMod.su(2000);
			for (Vec3d dir : new Vec3d[]{
					away, away.add(side.multiply(0.6)).normalize(),
					away.subtract(side.multiply(0.6)).normalize(), away.add(rise.multiply(.5)).normalize(),
					away.subtract(rise.multiply(.5)).normalize()}) {
				double d=FlightRouteSpace.coverDistance(drone,pos,dir,range);
				if (!Double.isFinite(d) && Math.abs(dir.dotProduct(rise))>.3) {
					// Probe across the flight lane, perpendicular to its axis even
					// during vertical retreats. Never substitute a terrain cell's
					// enclosing cube for its actual carved or rounded collision.
					var offset=side.crossProduct(dir).normalize().multiply(Math.min(.4,drone.getWidth()*.5));
					d=Math.min(FlightRouteSpace.coverDistance(drone,pos.add(offset),dir,range),
							FlightRouteSpace.coverDistance(drone,pos.subtract(offset),dir,range));
				}
				if (d < bestDist) {
					bestDist = d;
					best = dir;
				}
			}
			return best;
		}

		private static void alignAttitude(DroneEntity drone, Vec3d vel, Vec3d desire, float dt) {
			if (vel.lengthSquared() < 1e-6) return;
			FlightAttitude.steer(drone, vel, 9f, dt);
			float bank = FlightAttitude.bankTarget(vel, desire, 55f);
            if(drone.ufoEscort()!=null)bank+=drone.ufoEscort().trim(drone.moduleState());
			drone.setFlightRoll(FlightAttitude.approachAngle(drone.getFlightRoll(), bank, 6f, dt));
		}
	}
}
