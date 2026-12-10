package com.terminaldetector.drmd.world.level;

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
	public static final int BASE_Y = 9860;
	static final int RADIUS = 384;

	private static final int HEIGHT_VARIATION = 24;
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
		Registry.register(Registries.DENSITY_FUNCTION_TYPE, Identifier.of(DescentMod.MOD_ID, "lunar_terrain"), CODEC);
	}

	@Override
	public double sample(NoisePos pos) {
		int y = pos.blockY();
		if (y >= GROUND_MIN_Y && y < GROUND_MAX_Y) {
			double top = (GROUND_MAX_Y - y) / 16.0 - 1.0;
			return MathHelper.clamp(Math.min(ground.sample(pos), top), -1.0, 1.0);
		}
		if (y <= BASE_Y || y > SURFACE_Y + HEIGHT_VARIATION + 8) return -1.0;

		double x = (double) pos.blockX() - CENTER_X;
		double z = (double) pos.blockZ() - CENTER_Z;
		double distanceSquared = x * x + z * z;
		if (distanceSquared >= RADIUS * RADIUS) return -1.0;

		double distance = Math.sqrt(distanceSquared);
		double edgeFalloff = smoothStep(Math.max(0.0, (distance - 312.0) / (RADIUS - 312.0)));
		double surface = SURFACE_Y - 105.0 * edgeFalloff
				+ HEIGHT_VARIATION * MathHelper.clamp(roughness.sample(pos), -1.0, 1.0);
		for (Crater crater : CRATERS) surface += crater.profile(x, z);

		// Both the rim and the crust bottom taper into open space.
		double bottom = BASE_Y + 30.0 * edgeFalloff;
		double density = Math.min(Math.min(surface - y, y - bottom), (RADIUS - distance) * 0.5);
		return MathHelper.clamp(density / 8.0, -1.0, 1.0);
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
