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

/**
 * Seeded terrain for the native cubic Continuum noise router.
 * Noise is sampled in world XYZ. BCC handles loading, filling and saving each cube.
 */
public record ContinuumTerrain(DensityFunction ground, DensityFunction gallery,
                               DensityFunction crosscut, DensityFunction fault)
		implements DensityFunction.Base {
	public static final int BOTTOM_Y = -16_384;
	public static final int TOP_Y = 16_384;
	public static final int SURFACE_LIMIT_Y = 320;
	public static final int SHAFT_X = 256;
	public static final int SHAFT_Z = 0;
	public static final int SHAFT_BOTTOM_Y = -4_096;

	private static final int CRUST_BLEND_BOTTOM = -128;
	private static final int CRUST_BLEND_TOP = -64;
	private static final int FAULT_BOTTOM = -6_400;
	private static final int FAULT_TOP = -72;
	private static final double SHAFT_RADIUS = 12;
	private static final double SHAFT_WALL_SCALE = 6;

	private static final MapCodec<ContinuumTerrain> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			DensityFunction.FUNCTION_CODEC.fieldOf("ground").forGetter(ContinuumTerrain::ground),
			DensityFunction.FUNCTION_CODEC.fieldOf("gallery").forGetter(ContinuumTerrain::gallery),
			DensityFunction.FUNCTION_CODEC.fieldOf("crosscut").forGetter(ContinuumTerrain::crosscut),
			DensityFunction.FUNCTION_CODEC.fieldOf("fault").forGetter(ContinuumTerrain::fault)
	).apply(instance, ContinuumTerrain::new));
	private static final CodecHolder<ContinuumTerrain> CODEC_HOLDER = CodecHolder.of(CODEC);

	public static void register() {
		Registry.register(Registries.DENSITY_FUNCTION_TYPE, Identifier.of(DescentMod.MOD_ID, "continuum_terrain"), CODEC);
	}

	@Override
	public double sample(NoisePos pos) {
		int y = pos.blockY();
		if (y >= SURFACE_LIMIT_Y) return -1.0;
		if (y <= BOTTOM_Y + 16) return 1.0;

		double density = 1.0;
		if (y > CRUST_BLEND_BOTTOM) {
			double surface = MathHelper.clamp(ground.sample(pos), -1.0, 1.0);
			double surfaceCap = (SURFACE_LIMIT_Y - y) / 16.0 - 1.0;
			double blend = MathHelper.clamp(
					(double) (y - CRUST_BLEND_BOTTOM) / (CRUST_BLEND_TOP - CRUST_BLEND_BOTTOM), 0.0, 1.0);
			density = MathHelper.lerp(blend, density, Math.min(surface, surfaceCap));
		}
		if (y < FAULT_TOP) {
			density = Math.min(density, underground(pos, y));
		}
		if (y >= SHAFT_BOTTOM_Y) {
			double dx = (double) pos.blockX() - SHAFT_X;
			double dz = (double) pos.blockZ() - SHAFT_Z;
			if (Math.abs(dx) < 28 && Math.abs(dz) < 28) {
				// A single connected exploration shaft. Its walls drift without closing the center.
				double driftX = 4.0 * MathHelper.clamp(fault.sample(pos), -1.0, 1.0);
				double driftZ = 4.0 * MathHelper.clamp(gallery.sample(pos), -1.0, 1.0);
				double wall = (Math.hypot(dx - driftX, dz - driftZ) - SHAFT_RADIUS) / SHAFT_WALL_SCALE;
				double floor = (SHAFT_BOTTOM_Y - y) / SHAFT_WALL_SCALE;
				density = Math.min(density, Math.max(wall, floor));
			}
		}
		return MathHelper.clamp(density, -1.0, 1.0);
	}

	private double underground(NoisePos pos, int y) {
		double depth = (double) (FAULT_TOP - y) / (FAULT_TOP - BOTTOM_Y);
		double throat = MathHelper.lerp(depth, 0.18, 0.06);
		double distanceToGallery = (Math.abs(gallery.sample(pos)) - throat) * 8.0;
		if (distanceToGallery < 1.0) {
			// Intersect two folded volumes to get tubes rather than cutting an entire plane.
			distanceToGallery = Math.max(distanceToGallery, (Math.abs(crosscut.sample(pos)) - throat) * 8.0);
		}
		double topSeal = (y - FAULT_TOP + 16.0) / 16.0;
		double bottomSeal = (BOTTOM_Y + 64.0 - y) / 16.0;
		double cave = Math.max(distanceToGallery, Math.max(topSeal, bottomSeal));
		if (y < FAULT_BOTTOM || cave <= -1.0) return cave;
		double width = MathHelper.lerp(depth, 0.037, 0.019);
		double fissure = (Math.abs(fault.sample(pos)) - width) * 12.0;
		double fissureBottomSeal = (FAULT_BOTTOM - y + 32.0) / 32.0;
		return Math.min(cave, Math.max(fissure, Math.max(topSeal, fissureBottomSeal)));
	}

	@Override
	public DensityFunction apply(DensityFunctionVisitor visitor) {
		return visitor.apply(new ContinuumTerrain(ground.apply(visitor), gallery.apply(visitor),
				crosscut.apply(visitor), fault.apply(visitor)));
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
}
