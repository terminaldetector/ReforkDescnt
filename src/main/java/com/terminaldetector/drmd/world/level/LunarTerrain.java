package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.terminaldetector.drmd.DescentMod;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** Native noise router density for the single-Overworld lunar preset. */
public record LunarTerrain(DensityFunction ground, DensityFunction roughness) implements DensityFunction.Base {

	public static final int CENTER_X = 2048;
	public static final int CENTER_Z = 0;
	public static final int SURFACE_Y = 10_000;
	public static final int GROUND_MIN_Y = -64;
	public static final int GROUND_MAX_Y = 256; // Exclusive.
	public static final int BASE_Y = 4096;
	private static final int WIDTH = 50_000;
	// Expand away from the Earth spawn while keeping the original landing area and craters.
	public static final int MIN_X = CENTER_X - 1024;
	public static final int MAX_X = MIN_X + WIDTH;
	public static final int MIN_Z = CENTER_Z - WIDTH / 2;
	public static final int MAX_Z = MIN_Z + WIDTH;

	private static final int HEIGHT_VARIATION = 24;
	// Below the deepest crater, the volume can skip all surface noise.
	private static final int SOLID_INTERIOR_TOP = SURFACE_Y - HEIGHT_VARIATION - 128;
	private static final Crater[] CRATERS = {
			new Crater(-105, 74, 69, 32),
			new Crater(113, -91, 104, 45),
			new Crater(73, 152, 39, 16),
			new Crater(-142, -158, 57, 27)
	};
	private static final MapCodec<LunarTerrain> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			DensityFunction.FUNCTION_CODEC.fieldOf("ground").forGetter(LunarTerrain::ground),
			DensityFunction.FUNCTION_CODEC.fieldOf("roughness").forGetter(LunarTerrain::roughness)
	).apply(instance, LunarTerrain::new));
	private static final CodecHolder<LunarTerrain> CODEC_HOLDER = CodecHolder.of(CODEC);

	public static void register() {
		ForgeRegistries.register(Registries.DENSITY_FUNCTION_TYPE, Identifier.of(DescentMod.MOD_ID, "lunar_terrain"), CODEC);
	}

	@Override
	public double sample(NoisePos pos) {
		int y = pos.blockY();
		if (y >= GROUND_MIN_Y && y < GROUND_MAX_Y) {
			double top = (GROUND_MAX_Y - y) / 16.0 - 1.0;
			return MathHelper.clamp(Math.min(ground.sample(pos), top), -1.0, 1.0);
		}
		if (y < BASE_Y || y > SURFACE_Y + HEIGHT_VARIATION + 8) return -1.0;

		int x = pos.blockX();
		int z = pos.blockZ();
		if (x < MIN_X || x >= MAX_X || z < MIN_Z || z >= MAX_Z) return -1.0;
		if (y <= SOLID_INTERIOR_TOP) return 1.0;

		double surface = surfaceHeight(SURFACE_Y, x, z, roughness.sample(pos));
		return MathHelper.clamp((surface - y) / 8.0, -1.0, 1.0);
	}

	static double surfaceHeight(int referenceY, int x, int z, double roughness) {
		double height = referenceY + HEIGHT_VARIATION * MathHelper.clamp(roughness, -1.0, 1.0);
		for (Crater crater : CRATERS) height += crater.profile(x - CENTER_X, z - CENTER_Z);
		return height;
	}

	@Override
	public DensityFunction apply(DensityFunctionVisitor visitor) {
		return visitor.apply(new LunarTerrain(ground.apply(visitor), roughness.apply(visitor)));
	}

	@Override
	public double minValue() {
		return -1.0;
	}

	@Override
	public double maxValue() {
		return 1.0;
	}

	@Override
	public CodecHolder<? extends DensityFunction> getCodecHolder() {
		return CODEC_HOLDER;
	}

	private static double smoothStep(double value) {
		return value * value * (3.0 - 2.0 * value);
	}

	private record Crater(int x, int z, int radius, int depth) {
		double profile(double localX, double localZ) {
			double dx = localX - x;
			double dz = localZ - z;
			double distanceSquared = dx * dx + dz * dz;
			if (distanceSquared >= radius * radius * 1.44) return 0.0;
			double distance = Math.sqrt(distanceSquared) / radius;
			if (distance < 0.82) return depth * (smoothStep(distance / 0.82) - 1.0);
			return 6.0 * Math.sin(Math.PI * (distance - 0.82) / (1.2 - 0.82));
		}
	}
}
