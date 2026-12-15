package com.terminaldetector.drmd.weapon.core;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.shield.ShieldSystem;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.boss.dragon.EnderDragonPart;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.List;
import java.util.function.Consumer;

/**
 * Weapon firing framework — port of D6_Wep.FireProjectile / DirectDamage / SplashDamage.
 */
public final class WeaponCore {
	private WeaponCore() {}

	public static float radiusBlocks(float value) {
		return value > 20f ? (float) DescentMod.su(value) : value;
	}

	public static class FireConfig {
		public boolean fusionPortalCharge;
		public Entity owner;
		public Vec3d pos;
		public Vec3d dir;
		public float speed = 40f; // already in MC units preferred; if from Source use DescentMod.su
		public boolean speedIsSourceUnits = true;
		public String model = "default";
		public float scale = 1f;
		public DamageClass dmgClass = DamageClass.KINETIC;
		public float mass = 1f;
		public float gravity = 0f;
		public float drag = 0f;
		public float inherit = 1f;
		/** Optional launcher material-point velocity, in blocks per tick. */
		public Vec3d inheritedVelocity;
		public float recoil = 0f;
		public float life = 5f;
		public float directDamage = 0f;
		public float splashDamage = 0f;
		public float splashRadius = 0f;
		public boolean homing = false;
		/**
		 * Steer to the owner's current aim for the whole flight instead of to a target.
		 *
		 * <p>Separate from {@link #homing} because it is a different question: homing asks the warhead
		 * what to chase, this asks the pilot. Set both and the pilot wins — there is nothing sensible
		 * for a missile to do when a lock and a hand disagree.
		 */
		public boolean pilotGuided = false;
		public float turnRate = 90f;
		public Entity homeTarget;
		public int pierceCount = 0;
		public int colorR = 180, colorG = 220, colorB = 255;
		public Consumer<HitContext> onHit;
		/** Visual mesh: 0 bolt, 1 rocket, 2 orb, 3 drill. */
		public int meshKind = 0;
		public float visualScale = 1f;
		/** True → createExplosion crater (heavy ordinance). */
		public boolean worldBlast = false;
		public DescentRocketFire.Kind rocket;
		/** True → 3×3 soft carve on block hit (drill charge). */
		public boolean drillCarve = false;
		/** Fuse: when the warhead is allowed to go off. */
		public com.terminaldetector.drmd.weapon.projectile.FuseType fuse =
				com.terminaldetector.drmd.weapon.projectile.FuseType.IMPACT;
		/** Burn time for a TIMED fuse, seconds. */
		public float fuseSeconds = 0f;
		/** Dead time after launch before any fuse can trigger, seconds. */
		public float armSeconds = 0f;
		/** Trigger radius for a PROXIMITY fuse, blocks. */
		public float proximityRadius = 0f;
		/** True → an energy hit sets fire to what it burns through. */
		public boolean igniteOnHit = false;
	}

	public record HitContext(ProjectileEntity projectile, Entity hitEntity, Vec3d hitPos, Vec3d hitNormal, boolean isBlock) {}

	public static ProjectileEntity fireProjectile(FireConfig cfg) {
		if (cfg.owner == null || cfg.owner.getWorld().isClient) return null;
		ServerWorld world = (ServerWorld) cfg.owner.getWorld();

		// cfg.speed (Source units, speedIsSourceUnits=true — every caller in this codebase) and
		// DescentPlayerData.getFlightVelocity() are both blocks-*per-second*, Source/Descent's own
		// convention and the flight model's own internal one (ServerPlayerFlightTravelMixin divides
		// the same getFlightVelocity() by TICKS_PER_SECOND at its own hand-off to setVelocity).
		// ProjectileEntity.tick adds this vector to position once per *tick*, so both need that same
		// conversion here — previously missing, which is why rounds travelled roughly
		// TICKS_PER_SECOND (20x) their intended speed. cfg.owner.getVelocity() in the non-player
		// branch is already vanilla per-tick and is deliberately left alone.
		float spd = cfg.speedIsSourceUnits
				? (float) (DescentMod.su(cfg.speed) / DescentMod.TICKS_PER_SECOND)
				: cfg.speed;
		Vec3d dir = cfg.dir.normalize();
		Vec3d shipVel = Vec3d.ZERO;
		float inheritFactor = cfg.inherit;
		float recoilFactor = cfg.recoil;

		if (cfg.inheritedVelocity != null) {
			shipVel = cfg.inheritedVelocity;
		} else if (cfg.owner instanceof PlayerEntity player) {
			DescentPlayerData data = DescentPlayerData.get(player);
			shipVel = data.getFlightVelocity().multiply(1.0 / DescentMod.TICKS_PER_SECOND);
			inheritFactor *= data.getWepInherit();
			recoilFactor *= data.getWepRecoil();
		} else {
			shipVel = cfg.owner.getVelocity();
		}

		Vec3d vel = dir.multiply(spd).add(shipVel.multiply(inheritFactor));
		return spawnConfigured(world,cfg,vel,dir,recoilFactor,null,null);
	}

	/** Explicit ownerless static muzzle. The original owner-based API still rejects null owners. */
	public static ProjectileEntity fireAnchoredProjectile(ServerWorld world,net.minecraft.util.math.BlockPos source,
			FireConfig cfg,java.util.UUID target) {
		if(!com.terminaldetector.drmd.world.trap.PointDefenseInterception.mayLaunch(world,source,cfg,target))return null;
		float speed=cfg.speedIsSourceUnits?(float)(DescentMod.su(cfg.speed)/DescentMod.TICKS_PER_SECOND):cfg.speed;
		Vec3d dir=cfg.dir.normalize();
		return spawnConfigured(world,cfg,dir.multiply(speed),dir,0,source,target);
	}

	private static ProjectileEntity spawnConfigured(ServerWorld world,FireConfig cfg,Vec3d vel,Vec3d dir,
			float recoilFactor,net.minecraft.util.math.BlockPos anchor,java.util.UUID target) {
        return spawnConfigured(world,cfg,vel,dir,recoilFactor,anchor,target,null);
    }
    /** Existing owner/launch physics with explicit, independently validated mounted provenance. */
    public static ProjectileEntity fireMountedDefenseProjectile(com.terminaldetector.drmd.world.contraption.BlockBodyEntity body,
            net.minecraft.util.math.BlockPos cell,java.util.UUID principal,java.util.UUID claim,FireConfig cfg,java.util.UUID target){
        if(body==null||!(body.getWorld() instanceof ServerWorld world)||!com.terminaldetector.drmd.world.trap.PointDefenseInterception.mayLaunchMounted(world,body,cell,principal,claim,cfg,target))return null;
        var source=new ProjectileEntity.DefenseSource(null,target,world.getTime(),world.getTime()+1,body.getUuid(),cell.toImmutable(),principal,claim);
        return spawnConfigured(world,cfg,cfg.dir.normalize().multiply(cfg.speed).add(cfg.inheritedVelocity),cfg.dir.normalize(),0,null,target,source);
    }
    private static ProjectileEntity spawnConfigured(ServerWorld world,FireConfig cfg,Vec3d vel,Vec3d dir,
            float recoilFactor,net.minecraft.util.math.BlockPos anchor,java.util.UUID target,ProjectileEntity.DefenseSource mounted){

		ProjectileEntity proj = ModEntities.PROJECTILE.create(world);
		if (proj == null) return null;
		if(cfg.owner!=null)proj.setOwner(cfg.owner);
		proj.setPosition(cfg.pos);
		proj.setVelocity(vel);
		proj.setDamageClass(cfg.dmgClass);
		proj.setDirectDamage(cfg.directDamage);
		proj.setSplashDamage(cfg.splashDamage);
		// Splash radii from GMod are Source units when > ~20
		proj.setSplashRadius(radiusBlocks(cfg.splashRadius));
		proj.setLifeTicks((int) (cfg.life * 20));
		proj.setFusionPortalCharge(cfg.fusionPortalCharge);
		proj.setGravityStrength(cfg.gravity);
		proj.setDrag(cfg.drag);
		proj.setHoming(cfg.homing, cfg.turnRate, cfg.homeTarget);
		proj.setPilotGuided(cfg.pilotGuided);
		proj.setPierceCount(cfg.pierceCount);
		proj.setColorRgb(cfg.colorR, cfg.colorG, cfg.colorB);
		proj.setOnHit(cfg.onHit);
		proj.setVisualScale(cfg.visualScale);
		proj.setMeshKind(cfg.meshKind);
		proj.setWorldBlast(cfg.worldBlast);
		proj.setRocket(cfg.rocket);
		proj.setDrillCarve(cfg.drillCarve);
		proj.setFuse(cfg.fuse, cfg.fuseSeconds, cfg.armSeconds, cfg.proximityRadius);
		proj.setIgniteOnHit(cfg.igniteOnHit);
		if(anchor!=null)proj.configurePointDefense(anchor,target);
        if(mounted!=null&&(!(cfg.owner instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity body)
            ||!proj.configureMountedDefense(body,mounted.cell(),mounted.principal(),mounted.claim(),target)))return null;
		proj.synchronizeVisualVelocity();
		if (!world.spawnEntity(proj)) return null;
		if(anchor!=null||mounted!=null)com.terminaldetector.drmd.world.trap.PointDefenseInterception.track(proj);
		com.terminaldetector.drmd.network.ModNetworking.shotFx(world, cfg.pos,
				proj.getColorRgb(), cfg.visualScale, false);

		if(cfg.owner!=null)applyRecoil(cfg.owner, dir, recoilFactor);
		return proj;
	}

	public static void applyRecoil(Entity owner, Vec3d dir, float recoilSource) {
		if (recoilSource <= 0) return;
		Vec3d push = dir.normalize().multiply(-DescentMod.su(recoilSource) * 0.15);
		if (owner instanceof PlayerEntity player) {
			DescentPlayerData data = DescentPlayerData.get(player);
			if (data.isEnabled()) {
				data.setFlightVelocity(data.getFlightVelocity().add(push));
				return;
			}
		}
		owner.addVelocity(push.x, push.y, push.z);
		owner.velocityModified = true;
	}

	public static void directDamage(Entity attacker, Entity target, float amount, DamageClass dmgClass) {
		if (amount <= 0 || target == null || !target.isAlive()) return;
		if (target instanceof PlayerEntity ply) {
			DescentPlayerData data = DescentPlayerData.get(ply);
			amount = ShieldSystem.absorb(data, amount, dmgClass);
			if (amount <= 0) return;
		}
		DamageSource src = attacker == null ? target.getDamageSources().magic()
                : attacker instanceof LivingEntity living ? attacker.getDamageSources().mobAttack(living)
            : new DamageSource(attacker.getWorld().getRegistryManager().get(net.minecraft.registry.RegistryKeys.DAMAGE_TYPE).entryOf(net.minecraft.entity.damage.DamageTypes.MOB_PROJECTILE),attacker);
		if (attacker instanceof PlayerEntity p) {
			src = attacker.getDamageSources().playerAttack(p);
		}
		target.damage(src, amount);
	}

	public static void splashDamage(Entity attacker, ServerWorld world, Vec3d pos, float amount, float radius, DamageClass dmgClass) {
        splashDamage(attacker, world, pos, amount, radius, dmgClass, entity -> true);
    }

    public static void splashDamage(Entity attacker, ServerWorld world, Vec3d pos, float amount, float radius,
                                    DamageClass dmgClass, java.util.function.Predicate<Entity> allowed) {
        if (!(amount > 0 && radius > 0) || !Float.isFinite(radius) || !Float.isFinite(amount)) return;
		Box box = new Box(pos, pos).expand(radius);
		List<LivingEntity> list = world.getEntitiesByClass(LivingEntity.class, box, e -> e.isAlive() && e != attacker && !(e instanceof EnderDragonEntity) && allowed.test(e));
		for (LivingEntity e : list) {
			double dist = e.getPos().distanceTo(pos);
			if (dist > radius) continue;
			float falloff = (float) (1.0 - dist / radius);
			directDamage(attacker, e, amount * falloff, dmgClass);
			Vec3d knock = e.getPos().subtract(pos).normalize().multiply(0.4 * falloff);
			e.addVelocity(knock.x, knock.y + 0.1, knock.z);
			e.velocityModified = true;
		}
		// Living physical targets still receive their hull impulse. A physical
		// launcher remains vulnerable to its own returning blast.
		Entity shooter = attacker instanceof LivingEntity ? attacker : null;
		for (Entity e : com.terminaldetector.drmd.world.contraption.BodySpatialIndex.otherEntities(world, shooter, box,
				entity -> (entity instanceof PhysicsTarget || entity instanceof EndCrystalEntity || entity instanceof EnderDragonPart)
						&& CombatContacts.accepts(entity, shooter) && allowed.test(entity))) {
			if (e instanceof PhysicsTarget target) {
				target.weaponBlast(pos, amount, radius);
				continue;
			}
			double distanceSq = e.getBoundingBox().squaredMagnitude(pos);
			if (distanceSq >= radius * radius) continue;
			if (e instanceof EnderDragonPart part && !nearestPart(part, pos, distanceSq)) continue;
			if (e instanceof EndCrystalEntity crystal) {
				// A hit on the outside of intact bars must not erase the crystal
				// behind them. Let vanilla damage handle the fight callback.
				Vec3d centre = crystal.getBoundingBox().getCenter();
				if (!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(world, pos, centre)
						|| world.raycast(new RaycastContext(pos, centre, RaycastContext.ShapeType.COLLIDER,
						RaycastContext.FluidHandling.NONE, crystal)).getType() != HitResult.Type.MISS) continue;
			}
			directDamage(attacker, e, amount * (float)(1 - Math.sqrt(distanceSq) / radius), dmgClass);
		}
	}

	private static boolean nearestPart(EnderDragonPart part, Vec3d pos, double distanceSq) {
		for (EnderDragonPart other : part.owner.getBodyParts()) {
			if (other == part) continue;
			double otherSq = other.getBoundingBox().squaredMagnitude(pos);
			if (otherSq < distanceSq || (otherSq == distanceSq && other.getId() < part.getId())) return false;
		}
		return true;
	}

	public static void hitscan(LivingEntity owner, Vec3d start, Vec3d dir, float rangeSource, float damage, DamageClass dmgClass, Consumer<HitContext> onHit) {
		hitscan(owner, start, dir, rangeSource, damage, dmgClass, onHit, true, dmgClass == DamageClass.ENERGY || dmgClass == DamageClass.EXOTIC);
	}

	public static void hitscan(LivingEntity owner, Vec3d start, Vec3d dir, float rangeSource, float damage,
							   DamageClass dmgClass, Consumer<HitContext> onHit, boolean drawBeam, boolean meltBlocks) {
		if (owner.getWorld().isClient) return;
		ServerWorld world = (ServerWorld) owner.getWorld();
		double range = DescentMod.su(rangeSource);
		Vec3d end = start.add(dir.normalize().multiply(range));
		BlockHitResult blockHit = world.raycast(new RaycastContext(start, end,
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, owner));
		EntityHitResult entityHit = raycastEntities(owner, start, blockHit.getType() == HitResult.Type.MISS ? end : blockHit.getPos());

		Vec3d impact = end;
		if (entityHit != null) {
			impact = entityHit.getPos();
			if (entityHit.getEntity() instanceof PhysicsTarget target)
				target.weaponHit(impact, dir, damage);
			directDamage(owner, entityHit.getEntity(), damage, dmgClass);
			if (onHit != null) onHit.accept(new HitContext(null, entityHit.getEntity(), entityHit.getPos(), dir.negate(), false));
		} else if (blockHit.getType() != HitResult.Type.MISS) {
			impact = blockHit.getPos();
			// Blocks come apart in stages now: the hit carves a crater where it landed rather than
			// leaving the wall pristine until something else decides to remove it whole.
			com.terminaldetector.drmd.world.micro.BlockDamage.hit(
					world, blockHit.getBlockPos(), blockHit.getPos(), damage);
			if (meltBlocks) {
				int intensity = damage >= 100f ? 3 : (damage >= 50f ? 2 : 1);
				com.terminaldetector.drmd.weapon.fx.WeaponFx.melt(world, blockHit.getBlockPos(), intensity, owner);
			}
			if (onHit != null) onHit.accept(new HitContext(null, null, blockHit.getPos(), Vec3d.of(blockHit.getSide().getVector()), true));
		}
		if (drawBeam) {
			if (dmgClass == DamageClass.EXOTIC) {
				com.terminaldetector.drmd.weapon.fx.WeaponFx.beamExotic(world, start, impact);
			} else if (dmgClass == DamageClass.ENERGY) {
				com.terminaldetector.drmd.weapon.fx.WeaponFx.beamEnergy(world, start, impact);
			} else {
				com.terminaldetector.drmd.weapon.fx.WeaponFx.beam(world, start, impact,
						new org.joml.Vector3f(dmgClass.r / 255f, dmgClass.g / 255f, dmgClass.b / 255f), 0.95f);
			}
		}
	}

	public static EntityHitResult raycastEntities(LivingEntity owner, Vec3d start, Vec3d end) {
		Box box = new Box(start, end).expand(1.0);
		EntityHitResult best = null;
		double bestDist = Double.MAX_VALUE;
		for (Entity e : com.terminaldetector.drmd.world.contraption.BodySpatialIndex.otherEntities(owner.getWorld(), owner, box,
				ent -> CombatContacts.accepts(ent, owner))) {
			var opt = e instanceof PhysicsTarget target
					? target.physicsRaycast(start, end)
					: CombatContacts.traceBox(e, start, end);
			if (opt.isPresent()) {
				double d = start.squaredDistanceTo(opt.get());
				if (d < bestDist) {
					bestDist = d;
					best = new EntityHitResult(e, opt.get());
				}
			}
		}
		return best;
	}

	public static Vec3d muzzle(PlayerEntity player, float forward, float right, float up) {
        Vec3d mounted = com.terminaldetector.drmd.entity.SolHardpoints.equippedMuzzle(player);
        if (mounted != null) return mounted;
		DescentPlayerData data = DescentPlayerData.get(player);
		Vec3d look = data.shipForward(player);
		Vec3d rr = data.shipRight(player);
		Vec3d uu = data.shipUp(player);
		return player.getEyePos()
				.add(look.multiply(forward))
				.add(rr.multiply(right))
				.add(uu.multiply(up));
	}

	/**
	 * Muzzle from construction clusters — port of D6_Wep.MuzzleFor / D6_SCKBridge.GetMuzzle.
	 * Offsets are Source inches converted to blocks via /16.
	 */
	public static Vec3d muzzleFor(PlayerEntity player, String weaponId, int idx) {
		var off = com.terminaldetector.drmd.workshop.ConstructionRegistry.getMuzzle(weaponId, idx);
		return muzzle(player, off.mcFwd(), off.mcRgt(), off.mcUp());
	}

	/** All construction muzzle world positions for multi-barrel fire. */
	public static java.util.List<Vec3d> allMuzzles(PlayerEntity player, String weaponId) {
		java.util.Map<Integer, com.terminaldetector.drmd.workshop.WeaponClusters.MuzzleOffset> map =
				com.terminaldetector.drmd.workshop.ConstructionRegistry.getMuzzles(weaponId);
		java.util.ArrayList<Vec3d> out = new java.util.ArrayList<>();
		if (map.isEmpty()) {
			out.add(muzzle(player, 0.9f, 0.15f, -0.1f));
			return out;
		}
		java.util.TreeMap<Integer, com.terminaldetector.drmd.workshop.WeaponClusters.MuzzleOffset> sorted =
				new java.util.TreeMap<>(map);
		for (var e : sorted.entrySet()) {
			var o = e.getValue();
			out.add(muzzle(player, o.mcFwd(), o.mcRgt(), o.mcUp()));
		}
		return out;
	}

	/**
	 * Where the guns are pointing: down the ship's nose, not down the vanilla look vector.
	 *
	 * <p>This was {@code player.getRotationVec(1f)} while the muzzle positions beside it already came
	 * off the ship basis, so the rounds left the right hardpoints in the wrong direction. Vanilla
	 * builds that vector from yaw and pitch, and pitch is clamped to ±90° — there is no way to
	 * express "past vertical" in it at all, which is why firing never went 360. Rolled or inverted it
	 * is wrong by the whole bank angle.
	 *
	 * <p>Every weapon aims through here, so this is the only place it needed fixing. Falls back to
	 * the look vector when there is no valid attitude — on foot, that is the correct answer.
	 */
	public static Vec3d aimDir(PlayerEntity player) {
		return DescentPlayerData.get(player).shipForward(player);
	}
}
