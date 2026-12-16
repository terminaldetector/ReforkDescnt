package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

public final class AtmosphereRules {
	private static final int AMBIENT_PER_SCAN = 4, AMBIENT_PER_WORLD_TICK = 8;
	private static final int EVAPORATION_PER_SCAN = 8, EVAPORATION_PER_WORLD_TICK = 16;
	private static final Map<ServerWorld, FluidEffects> FLUID_EFFECTS = new WeakHashMap<>();

	private static final class FluidEffects {
		long tick = Long.MIN_VALUE;
		int evaporated;
		final Set<BlockPos> puffs = new HashSet<>();
	}

	private AtmosphereRules() {}

    static boolean active(ServerWorld world) {
        return world.getRegistryKey().equals(World.OVERWORLD) && AtmosphereColumn.applies(world);
    }

    public static boolean isWeightlessFluid(World world, double x, double y, double z) {
        if (world == null) return false;
        if (world.getRegistryKey().equals(World.END)) return true;
        if (!AtmosphereColumn.applies(world) || AtmosphereBand.at(world, x, y, z) != AtmosphereBand.NEAR_SPACE)
            return false;
        return y < com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile.MOON_APPROACH_START
                || !com.terminaldetector.drmd.world.gravity.MoonGravity.inFlightZone(world, new Vec3d(x,y,z));
    }

	/** Thin air still vaporizes free water. Weightless fluid gets a small visual cue. */
	public static void tickWaterSuppression(ServerWorld world, BlockPos center, int radius) {
		if (!world.getServer().isOnThread() || !active(world)) return;
		AtmosphereBand band = AtmosphereBand.at(world, center.getX(), center.getY(), center.getZ());
		boolean weightless = isWeightlessFluid(world, center.getX(), center.getY(), center.getZ());
		if (!band.suppressFreeWater && !weightless) return;

		var effects = fluidEffects(world);
		int budget = weightless ? Math.min(AMBIENT_PER_SCAN, AMBIENT_PER_WORLD_TICK - effects.puffs.size())
				: Math.min(EVAPORATION_PER_SCAN, EVAPORATION_PER_WORLD_TICK - effects.evaporated);
		if (budget <= 0) return;

		int extent = Math.max(0, Math.min(2, radius));
		int minX = center.getX() - extent, maxX = center.getX() + extent;
		int minY = Math.max(world.getBottomY(), center.getY() - 2), maxY = Math.min(world.getTopY() - 1, center.getY() + 2);
		int minZ = center.getZ() - extent, maxZ = center.getZ() + extent;
		if (minY > maxY) return;

		// A 5-wide scan intersects at most two 16-block cubes per axis.
		int cubeX = minX >> 4, cubeY = minY >> 4, cubeZ = minZ >> 4;
		var loaded = loadedCubes(world, cubeX, cubeY, cubeZ, maxX >> 4, maxY >> 4, maxZ >> 4);
		BlockPos.Mutable pos = new BlockPos.Mutable();
		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					var column = loaded[cubeIndex((x >> 4) - cubeX, (y >> 4) - cubeY, (z >> 4) - cubeZ)];
					if (column == null) continue;
					pos.set(x, y, z);
					var state = column.getBlockState(pos);
					if (weightless) {
						if ((!state.isOf(Blocks.WATER) && !state.isOf(Blocks.LAVA)) || !markPuff(effects, pos)) continue;
						world.spawnParticles(ParticleTypes.CLOUD, x + .5, y + .5, z + .5, 1, .1, .1, .1, .005);
					} else {
						if (!state.isOf(Blocks.WATER) || !AtmosphereBand.at(world, x, y, z).suppressFreeWater
								|| isWeightlessFluid(world, x, y, z) || !WorldEditSafety.mayChange(world, pos, null)
								|| !world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL)) continue;
						effects.evaporated++;
						if (markPuff(effects, pos)) steam(world, pos);
					}
					if (--budget == 0) return;
				}
			}
		}
	}

	/** Deep pressure: one bounded steam puff from an exposed, loaded magma vent. */
	public static void tickDeepPressure(ServerWorld world, BlockPos center) {
		if (!world.getServer().isOnThread() || !active(world)) return;
		if (!AtmosphereBand.at(world, center.getX(), center.getY(), center.getZ()).highPressure) return;
		if (world.getRandom().nextInt(40) != 0) return;
		var effects = fluidEffects(world);
		if (effects.puffs.size() >= AMBIENT_PER_WORLD_TICK) return;

		var access = WorldAccess.of(world);
		BlockPos.Mutable pos = new BlockPos.Mutable();
		for (int i = 0; i < 8; i++) {
			pos.set(center.getX() + world.getRandom().nextInt(9) - 4,
					center.getY() + world.getRandom().nextInt(5) - 2,
					center.getZ() + world.getRandom().nextInt(9) - 4);
			var state = access.readIfLoaded(pos).orElse(null);
			if (state == null || !state.isOf(Blocks.LAVA) && !state.isOf(Blocks.MAGMA_BLOCK)) continue;
			BlockPos above = pos.up();
			var surface = access.readIfLoaded(above).orElse(null);
			if (surface == null || !surface.isAir() || !markPuff(effects, above)) continue;
			steam(world, above);
			return;
		}
	}

	private static WorldChunk[] loadedCubes(ServerWorld world, int x, int y, int z, int maxX, int maxY, int maxZ) {
		var loaded = new WorldChunk[8];
		var access = WorldAccess.of(world);
		for (int cx = x; cx <= maxX; cx++) {
			for (int cz = z; cz <= maxZ; cz++) {
				WorldChunk column = null;
				for (int cy = y; cy <= maxY; cy++) {
					if (!access.isVolumeAvailable(new D6ChunkPos(cx, cy, cz))) continue;
					if (column == null) column = CubicAvailability.loadedColumn(world, cx, cz);
					loaded[cubeIndex(cx - x, cy - y, cz - z)] = column;
				}
			}
		}
		return loaded;
	}

	private static int cubeIndex(int x, int y, int z) {
		return x | y << 1 | z << 2;
	}

	private static FluidEffects fluidEffects(ServerWorld world) {
		var effects = FLUID_EFFECTS.computeIfAbsent(world, key -> new FluidEffects());
		long tick = world.getServer().getTicks();
		if (effects.tick != tick) {
			effects.tick = tick;
			effects.evaporated = 0;
			effects.puffs.clear();
		}
		return effects;
	}

	private static boolean markPuff(FluidEffects effects, BlockPos pos) {
		return effects.puffs.size() < AMBIENT_PER_WORLD_TICK && effects.puffs.add(pos.toImmutable());
	}

	static void steam(ServerWorld world, BlockPos at) {
		SmokeSystem.emit(world, Vec3d.ofCenter(at), SmokeSystem.Source.STEAM, .7f, .6f, 22, new Vec3d(0, .06, 0));
	}

	/** Amplify explosion power by band (tunnel shockwaves in deep pressure). */
	public static float scaleBlast(double y, float base) {
		return base * AtmosphereBand.at(y).blastScale;
	}
}
