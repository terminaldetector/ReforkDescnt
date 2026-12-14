package com.terminaldetector.drmd.weapon.fx;

import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.DescentRocketFire;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.pickup.BlastBlockDrops;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereRules;
import com.terminaldetector.drmd.world.fire.FireSystem;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

/**
 * Shared weapon VFX / terrain effects — beams, melt stages, blasts, drill carve.
 * Reuses SmokeSystem / FireSystem / AtmosphereRules (same stack as bomb bay).
 */
public final class WeaponFx {
	private WeaponFx() {}

	/** Particle beam along a segment (engineer laser look). */
	public static void beam(ServerWorld world, Vec3d from, Vec3d to, Vector3f color, float size) {
		beam(world, from, to, color, size, 96);
	}

	private static void beam(ServerWorld world, Vec3d from, Vec3d to, Vector3f color, float size, int segmentLimit) {
		Vec3d delta = to.subtract(from);
		double len = delta.length();
		if (len < 1e-4) return;
		int n = MathHelper.clamp((int) (len * 3.5), 6, segmentLimit);
		var dust = new DustParticleEffect(color, size);
		for (int i = 0; i <= n; i++) {
			Vec3d p = from.add(delta.multiply(i / (double) n));
			world.spawnParticles(dust, p.x, p.y, p.z, 1, 0, 0, 0, 0);
		}
		world.spawnParticles(ParticleTypes.END_ROD, to.x, to.y, to.z, 2, 0.05, 0.05, 0.05, 0.01);
	}

	public static void beamEnergy(ServerWorld world, Vec3d from, Vec3d to) {
		beam(world, from, to, new Vector3f(0.35f, 1f, 0.55f), 1.05f);
	}

	public static void beamDrill(ServerWorld world, Vec3d from, Vec3d to) {
		beamDrill(world, from, to, false);
	}

	/** Drill / tunnel cutter beam — denser when {@code heavy}. */
	public static void beamDrill(ServerWorld world, Vec3d from, Vec3d to, boolean heavy) {
		beamDrill(world, from, to, heavy, true);
	}

	public static void beamDrill(ServerWorld world, Vec3d from, Vec3d to, boolean heavy, boolean materialContact) {
		float size = heavy ? 1.55f : 1.15f;
		Vector3f color = heavy
				? new Vector3f(1f, 0.28f, 0.05f)
				: new Vector3f(1f, 0.55f, 0.12f);
		beam(world, from, to, color, size, 24);
		if (!materialContact) return;
		int lava = heavy ? 8 : 2;
		int flame = heavy ? 12 : 4;
		world.spawnParticles(ParticleTypes.LAVA, to.x, to.y, to.z, lava, 0.25, 0.25, 0.25, 0.03);
		world.spawnParticles(ParticleTypes.FLAME, to.x, to.y, to.z, flame, 0.18, 0.18, 0.18, 0.02);
		SmokeSystem.emit(world, to, heavy ? SmokeSystem.Source.INDUSTRIAL : SmokeSystem.Source.DAMAGE,
				heavy ? 1.6f : 0.7f, heavy ? 0.55f : 0.3f, heavy ? 80 : 40);
	}

	/** Hard cutting makes sparks and dust only when actual material changes. */
	public static void beamColdDrill(ServerWorld world, Vec3d from, Vec3d to, boolean pilot, boolean cut) {
		var color = pilot ? new Vector3f(.28f, .82f, 1f) : new Vector3f(1f, .62f, .18f);
		beam(world, from, to, color, pilot ? .68f : 1.08f, 24);
		if (!cut) return;
		double spread = pilot ? .18 : .4;
		world.spawnParticles(ParticleTypes.CRIT, to.x, to.y, to.z, pilot ? 3 : 6, spread, spread, spread, .02);
		SmokeSystem.emit(world, to, SmokeSystem.Source.INDUSTRIAL, pilot ? .55f : 1.1f, .28f, 22);
	}

	public static void beamExotic(ServerWorld world, Vec3d from, Vec3d to) {
		beam(world, from, to, new Vector3f(0.2f, 0.9f, 1f), 1.1f);
	}

	/**
	 * Mega Beam FP look — thick white core + saturated cyan sheath (Mega Man-style).
	 * Dense enough to read as a solid column, not a particle trickle.
	 */
	public static void megaBeam(ServerWorld world, Vec3d from, Vec3d to) {
		Vec3d delta = to.subtract(from);
		double len = delta.length();
		if (len < 1e-4) return;
		int n = MathHelper.clamp((int) (len * 5.5), 12, 160);
		Vector3f sheath = new Vector3f(0.25f, 0.95f, 1f);
		Vector3f core = new Vector3f(1f, 1f, 1f);
		for (int i = 0; i <= n; i++) {
			Vec3d p = from.add(delta.multiply(i / (double) n));
			world.spawnParticles(new DustParticleEffect(sheath, 2.4f), p.x, p.y, p.z, 2, 0.08, 0.08, 0.08, 0);
			world.spawnParticles(new DustParticleEffect(core, 1.15f), p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
			if (i % 3 == 0) {
				world.spawnParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.04, 0.04, 0.04, 0.0);
			}
		}
		world.spawnParticles(ParticleTypes.FLASH, to.x, to.y, to.z, 1, 0, 0, 0, 0);
		world.spawnParticles(ParticleTypes.CRIT, to.x, to.y, to.z, 10, 0.35, 0.35, 0.35, 0.08);
		SmokeSystem.emit(world, to, SmokeSystem.Source.DAMAGE, 1.1f, 0.4f, 50);
		world.playSound(null, to.x, to.y, to.z, SoundEvents.BLOCK_BEACON_ACTIVATE,
				SoundCategory.PLAYERS, 0.35f, 1.85f);
	}

	/**
	 * Soft “оплавление”: heat stage → soften → break. Intensity 1..3.
	 * Reuses existing block palette (no new assets).
	 */
	public static boolean melt(ServerWorld world, BlockPos pos, int intensity, Entity breaker) {
        return melt(world, pos, intensity, breaker, null);
    }

    /** A stationary rig also collects shards from the heated rim through its own outlet. */
    public static boolean melt(ServerWorld world, BlockPos pos, int intensity, Entity breaker,
                               java.util.function.BiPredicate<BlockPos, BlockState> outlet) {
        if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,pos,breaker))return false;
        if(world.getBlockEntity(pos)!=null && !(world.getBlockEntity(pos) instanceof com.terminaldetector.drmd.world.micro.CarvedBlockEntity))return false;
		BlockState st = world.getBlockState(pos);
		if (st.isAir() || st.getHardness(world, pos) < 0 || st.isOf(Blocks.BEDROCK)) return false;
		float hard = st.getHardness(world, pos);
		if (hard >= 50) return false;

		world.spawnParticles(ParticleTypes.FLAME,
				pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
				4 + intensity * 2, 0.25, 0.25, 0.25, 0.01);
		world.playSound(null, pos, SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.BLOCKS,
				0.25f + intensity * 0.1f, 1.4f + world.getRandom().nextFloat() * 0.3f);

		BlockState next = meltStage(st, intensity);
		if (next == null) {
			if (intensity >= 2 && hard < 20) {
				return outlet != null ? outlet.test(pos, st) : world.breakBlock(pos, true, breaker);
			}
			return false;
		}
        if(next.equals(st))return false;
		if (next.isAir()) {
			return outlet != null ? outlet.test(pos, st) : world.breakBlock(pos, true, breaker);
		} else {
			world.setBlockState(pos, next, Block.NOTIFY_ALL);
			if (intensity >= 2 && world.getRandom().nextInt(4) == 0) {
				FireSystem.ignite(world, pos.up(), 1);
			}
		}
		return true;
	}

	private static BlockState meltStage(BlockState st, int intensity) {
		if (st.isOf(Blocks.OBSIDIAN) || st.isOf(Blocks.CRYING_OBSIDIAN)) {
			return intensity >= 3 ? Blocks.AIR.getDefaultState() : Blocks.MAGMA_BLOCK.getDefaultState();
		}
        if(st.isOf(Blocks.COBBLESTONE) || st.isOf(Blocks.COBBLED_DEEPSLATE))return intensity>=2?Blocks.AIR.getDefaultState():null;
		if (st.isOf(Blocks.STONE) || st.isOf(Blocks.DEEPSLATE)
				|| st.isOf(Blocks.STONE_BRICKS) || st.isOf(Blocks.DEEPSLATE_BRICKS)) {
			return intensity >= 2 ? Blocks.COBBLESTONE.getDefaultState() : Blocks.COBBLED_DEEPSLATE.getDefaultState();
		}
		if (st.isOf(Blocks.IRON_ORE) || st.isOf(Blocks.DEEPSLATE_IRON_ORE) || st.isOf(Blocks.IRON_BLOCK)
				|| st.isOf(Blocks.GOLD_BLOCK) || st.isOf(Blocks.COPPER_BLOCK)) {
			return Blocks.MAGMA_BLOCK.getDefaultState();
		}
		if (st.isOf(Blocks.SAND) || st.isOf(Blocks.RED_SAND) || st.isOf(Blocks.GLASS)
				|| st.isOf(Blocks.SANDSTONE)) {
			return intensity >= 2 ? Blocks.AIR.getDefaultState() : Blocks.GLASS.getDefaultState();
		}
		if (st.isOf(Blocks.NETHERRACK) || st.isOf(Blocks.MAGMA_BLOCK)) {
			return intensity >= 2 ? Blocks.AIR.getDefaultState() : Blocks.MAGMA_BLOCK.getDefaultState();
		}
		if (st.isOf(Blocks.ICE) || st.isOf(Blocks.PACKED_ICE) || st.isOf(Blocks.BLUE_ICE)
				|| st.isOf(Blocks.SNOW_BLOCK)) {
			return Blocks.WATER.getDefaultState();
		}
		if (intensity >= 3) return Blocks.AIR.getDefaultState();
		return null;
	}

	/**
	 * Heavy-weapon blast — shield-aware splash + smoke/fire + optional soft crater.
	 * Avoids stacking vanilla explosion entity damage on top of WeaponCore splash.
	 */
	public static void explode(Entity attacker, ServerWorld world, Vec3d pos,
							   float splashDamage, float splashRadiusBlocks,
							   DamageClass dmgClass, boolean breakBlocks) {
		explode(attacker,world,pos,splashDamage,splashRadiusBlocks,dmgClass,breakBlocks,null);
	}

	public static void explode(Entity attacker, ServerWorld world, Vec3d pos, float splashDamage,
			float splashRadiusBlocks, DamageClass dmgClass, boolean breakBlocks, Runnable structuralImpact) {
		explode(attacker, world, pos, splashDamage, splashRadiusBlocks, dmgClass, breakBlocks, structuralImpact, null);
	}

	public static void explode(Entity attacker, ServerWorld world, Vec3d pos, float splashDamage,
			float splashRadiusBlocks, DamageClass dmgClass, boolean breakBlocks, Runnable structuralImpact,
			DescentRocketFire.Kind rocket) {
		if (splashDamage > 0 && splashRadiusBlocks > 0) {
			WeaponCore.splashDamage(attacker, world, pos, splashDamage, splashRadiusBlocks, dmgClass);
		}
		// The splash already acted on existing bodies. Newly detached material gets the
		// structural impulse and is not shredded by a second pass from this same rocket.
		boolean protectTerrain = (attacker instanceof net.minecraft.entity.boss.WitherEntity
				|| attacker instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity)
				&& !world.getGameRules().getBoolean(net.minecraft.world.GameRules.DO_MOB_GRIEFING);
		if (!protectTerrain && structuralImpact != null) structuralImpact.run();
		float power = AtmosphereRules.scaleBlast(pos.y,
				MathHelper.clamp(splashRadiusBlocks * 0.55f, 1.15f, 7.5f));
		SmokeSystem.emitExplosion(world, pos, power);
		world.spawnParticles(ParticleTypes.EXPLOSION, pos.x, pos.y, pos.z, 1, 0, 0, 0, 0);
		if (power > 2.8f) {
			world.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, pos.x, pos.y, pos.z, 1, 0, 0, 0, 0);
		}
		world.playSound(null, pos.x, pos.y, pos.z, SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS,
				0.7f + power * 0.08f, 0.85f + world.getRandom().nextFloat() * 0.2f);
		if (protectTerrain) return;
		if (breakBlocks) {
			int r = MathHelper.clamp((int) (splashRadiusBlocks * 0.65f), 1, 5);
			// Only the named player missiles can breach these two materials. Keep bedrock,
			// portal frames and other high-resistance blocks on the usual material path.
			double breach = rocket == DescentRocketFire.Kind.SMART ? 1.25
					: rocket == DescentRocketFire.Kind.HEAVY ? 2.5
					: rocket == DescentRocketFire.Kind.MEGA ? 5.0 : 0;
			BlockPos center = BlockPos.ofFloored(pos);
            var affected=new java.util.ArrayList<BlockPos>();
            boolean expanded=com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world);
			var access=com.terminaldetector.drmd.world.access.WorldAccess.of(world);
			for (BlockPos p : BlockPos.iterate(center.add(-r, -r, -r), center.add(r, r, r))) {
				if (p.getSquaredDistance(center) > r * r) continue;
                if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,p,attacker))continue;
				BlockState st=access.readIfLoaded(p).orElse(null);
				if(st==null||st.isAir())continue;
				float hardness=st.getHardness(world,p);
				double pressure=power*24*Math.max(0,1-p.toCenterPos().distanceTo(pos)/(r+.75));
				boolean breaks=expanded?com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse.canBreak(world,p,st,pressure)
				    :hardness>=0&&hardness<15&&world.getRandom().nextFloat()<.55f;
				if (breach > 0 && (st.isOf(Blocks.OBSIDIAN) || st.isOf(Blocks.CRYING_OBSIDIAN))
						&& p.toCenterPos().squaredDistanceTo(pos) <= breach * breach) breaks = true;
				if(breaks)affected.add(p.toImmutable());
			}
			breakTerrain(world, affected, attacker, pos, power);
			if (rocket == DescentRocketFire.Kind.MEGA && attacker instanceof net.minecraft.entity.player.PlayerEntity player)
				AtomicCrater.start(world, player, pos, power);
		}
		if (dmgClass == DamageClass.EXPLOSIVE && power > 2.4f) {
			FireSystem.igniteBlast(world, BlockPos.ofFloored(pos),
					3 + (int) power, Math.max(2, (int) (splashRadiusBlocks * 0.35f)));
		}
	}

    static void breakTerrain(ServerWorld world, java.util.List<BlockPos> affected,
                             Entity attacker, Vec3d pos, float power) {
        var structuralCuts=com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse.capture(world,affected);
        if(com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world))com.terminaldetector.drmd.world.contraption.StructureCollapse.explosion(world,affected,pos,power,
            p->com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,p,attacker));
        BlastBlockDrops.breakBlocks(world, affected, attacker);
        com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse.finish(world,structuralCuts,pos,power,
            p->com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,p,attacker));
    }

	/** Soft carve — default 3×3×3 (radius 1). */
	public static void drillCarve(ServerWorld world, BlockPos center, Entity breaker) {
		drillCarve(world, center, breaker, 1);
	}

	/**
	 * Soft carve sphere-ish cube of {@code radius} (1 → 3³, 2 → 5³).
	 * Emits industrial smoke from the cut face.
	 */
	public static void drillCarve(ServerWorld world, BlockPos center, Entity breaker, int radius) {
		int r = MathHelper.clamp(radius, 1, 4);
		float maxHard = r >= 2 ? 35f : 20f;
		int melted = 0;
		for (BlockPos p : BlockPos.iterate(center.add(-r, -r, -r), center.add(r, r, r))) {
			int dx = p.getX() - center.getX();
			int dy = p.getY() - center.getY();
			int dz = p.getZ() - center.getZ();
			if (dx * dx + dy * dy + dz * dz > (r + 0.35f) * (r + 0.35f)) continue;
            if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,p,breaker) || world.getBlockEntity(p)!=null && !(world.getBlockEntity(p) instanceof com.terminaldetector.drmd.world.micro.CarvedBlockEntity))continue;
			BlockState st = world.getBlockState(p);
			float h = st.getHardness(world, p);
			if (!st.isAir() && h >= 0 && h < maxHard && !st.isOf(Blocks.BEDROCK)) {
				if (world.getRandom().nextInt(4) == 0) melt(world, p, r >= 2 ? 3 : 2, breaker);
				else world.breakBlock(p, true, breaker);
				melted++;
			}
		}
		world.spawnParticles(ParticleTypes.LAVA,
				center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
				6 + r * 4, 0.35 * r, 0.35 * r, 0.35 * r, 0.02);
		if (melted > 0) {
			SmokeSystem.emit(world, Vec3d.ofCenter(center), SmokeSystem.Source.INDUSTRIAL,
					0.8f + r * 0.35f, 0.35f + r * 0.1f, 50 + r * 20);
		}
	}

	/**
	 * Continuous tunnel bore — clears a capsule of {@code radius} along {@code dir} for
	 * {@code length} blocks from {@code origin}, chamfered to quarter-cell precision at the
	 * boundary rather than a whole-block sphere silhouette (see
	 * {@link com.terminaldetector.drmd.world.micro.TunnelCarving#carveCapsule}).
	 */
	public static int drillTunnel(ServerWorld world, BlockPos origin, Vec3d dir,
								  LivingEntity breaker, int radius, int length) {
        return drillTunnel(world,origin,dir,breaker,radius,length,false);
    }
    public static int drillTunnel(ServerWorld world,BlockPos origin,Vec3d dir,
            LivingEntity breaker,int radius,int length,boolean compactDrops) {
		Vec3d n = dir.lengthSquared() < 1e-6 ? new Vec3d(0, 0, 1) : dir.normalize();
		int r = MathHelper.clamp(radius, 1, 4);
		int len = MathHelper.clamp(length, 1, 12);

		// The swept shape a chain of per-step spheres always was — a sphere of radius r moving from
		// step 0 to step len-1 along n is exactly the capsule between those two points, just found
		// here per whole block before instead of per quarter-cell. See TunnelCarving for why a fixed
		// plane (like the Descent shaft's own boundary pass) does not cover this: a drill's axis is
		// not always vertical or even horizontal — the engineer's own tool fires along full look
		// pitch — so every candidate block is measured against the segment directly.
		Vec3d segStart = Vec3d.ofCenter(origin);
		Vec3d segEnd = segStart.add(n.multiply(len - 1));
		int carved = com.terminaldetector.drmd.world.micro.TunnelCarving.carveCapsule(
				world, segStart, segEnd, r, breaker,compactDrops);

		for (int step = 0; step < len; step++) {
			if (step % 2 != 0) continue;
			Vec3d at = segStart.add(n.multiply(step));
			SmokeSystem.emit(world, at, SmokeSystem.Source.INDUSTRIAL, 1.4f, 0.5f, 70);
			world.spawnParticles(ParticleTypes.FLAME, at.x, at.y, at.z, 6, 0.4, 0.4, 0.4, 0.02);
		}
		if (carved > 0) {
			Vec3d end = Vec3d.ofCenter(origin).add(n.multiply(len - 1));
			world.spawnParticles(ParticleTypes.EXPLOSION, end.x, end.y, end.z, 1, 0, 0, 0, 0);
			world.playSound(null, end.x, end.y, end.z, SoundEvents.ENTITY_GENERIC_EXPLODE,
					SoundCategory.BLOCKS, 0.35f, 1.4f);
		}
		return carved;
	}
}
