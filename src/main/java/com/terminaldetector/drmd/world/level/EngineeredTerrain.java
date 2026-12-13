package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.terminaldetector.drmd.DescentMod;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.surfacebuilder.MaterialRules;

public record EngineeredTerrain(EngineeredLandscape profile, DensityFunction terrain) implements DensityFunction.Base {
    private static final MapCodec<EngineeredTerrain> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            EngineeredLandscape.CODEC.fieldOf("profile").forGetter(EngineeredTerrain::profile),
            DensityFunction.FUNCTION_CODEC.fieldOf("terrain").forGetter(EngineeredTerrain::terrain)
    ).apply(instance, EngineeredTerrain::new));
    private static final CodecHolder<EngineeredTerrain> HOLDER = CodecHolder.of(CODEC);

    public static void register() {
        var id = Identifier.of(DescentMod.MOD_ID, "engineered_landscape");
        ForgeRegistries.register(Registries.DENSITY_FUNCTION_TYPE, id, CODEC);
        ForgeRegistries.register(Registries.MATERIAL_RULE, id, Cladding.CODEC);
    }

    @Override public double sample(NoisePos pos) {
        return profile.density(terrain.sample(pos), pos.blockX(), pos.blockY(), pos.blockZ());
    }
    @Override public DensityFunction apply(DensityFunctionVisitor visitor) {
        return visitor.apply(new EngineeredTerrain(profile, terrain.apply(visitor)));
    }
    @Override public double minValue() { return Math.min(-1, terrain.minValue()); }
    @Override public double maxValue() { return Math.max(1, terrain.maxValue()); }
    @Override public CodecHolder<EngineeredTerrain> getCodecHolder() { return HOLDER; }

    private static final class Cladding extends MaterialRules implements MaterialRules.MaterialRule {
        private static final MapCodec<Cladding> CODEC = EngineeredLandscape.CODEC.fieldOf("profile")
                .xmap(Cladding::new, value -> value.profile);
        private static final CodecHolder<Cladding> HOLDER = CodecHolder.of(CODEC);
        private final EngineeredLandscape profile;
        private Cladding(EngineeredLandscape profile) { this.profile = profile; }

        @Override public CodecHolder<Cladding> codec() { return HOLDER; }
        @Override public BlockStateRule apply(MaterialRuleContext context) {
            return (x, y, z) -> {
                if (profile == EngineeredLandscape.ABYSS_COMPLEX) {
                    var bench = AbyssDrillBay.material(x, y, z);
                    if (bench != null) return bench;
                }
                if (!profile.hasCladding(x, y, z)) return null;
                if (Math.floorMod(x, 32) < 3 && Math.floorMod(z, 32) < 3
                        && Math.floorMod(y, 48) < 3) return Blocks.SEA_LANTERN.getDefaultState();
                return switch (profile) {
                    case ABYSS_COMPLEX -> Blocks.DEEPSLATE_TILES.getDefaultState();
                    case VERTICAL_MEGACITY -> Blocks.STONE_BRICKS.getDefaultState();
                    case ORBITAL_RUINS -> Blocks.CUT_COPPER.getDefaultState();
                };
            };
        }
    }
}
