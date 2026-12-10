package com.terminaldetector.drmd.world.psychedelic;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.DescentMod;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** Exposes the same volume to native cube generation and density-based far terrain sampling. */
public final class InfinityPsychedelicTerrain implements DensityFunction.Base {
	private static final MapCodec<InfinityPsychedelicTerrain> CODEC = DensityFunction.FUNCTION_CODEC
			.fieldOf("world_variation").xmap(InfinityPsychedelicTerrain::new, terrain -> terrain.worldVariation);
	private static final CodecHolder<InfinityPsychedelicTerrain> CODEC_HOLDER = CodecHolder.of(CODEC);

	private final DensityFunction worldVariation;
	private final InfinityPsychedelicVolume volume;

	private InfinityPsychedelicTerrain(DensityFunction worldVariation) {
		this.worldVariation = worldVariation;
		// RandomState seeds this child before apply creates the runtime terrain. Anchor samples
		// choose a permanent layout once without a mutable RNG or a noise lookup per block.
		long first = Double.doubleToLongBits(worldVariation.sample(new UnblendedNoisePos(37, 19, -73)));
		long second = Double.doubleToLongBits(worldVariation.sample(new UnblendedNoisePos(-211, 113, 157)));
		this.volume = new InfinityPsychedelicVolume(first ^ Long.rotateLeft(second, 31));
	}

	public static void register() {
		Registry.register(Registries.DENSITY_FUNCTION_TYPE, Identifier.of(DescentMod.MOD_ID, "infinity_psychedelic"), CODEC);
	}

	@Override
	public double sample(NoisePos pos) {
		return volume.density(pos.blockX(), pos.blockY(), pos.blockZ());
	}

	@Override
	public DensityFunction apply(DensityFunctionVisitor visitor) {
		return visitor.apply(new InfinityPsychedelicTerrain(worldVariation.apply(visitor)));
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
