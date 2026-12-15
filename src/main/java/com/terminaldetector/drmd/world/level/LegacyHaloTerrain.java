package com.terminaldetector.drmd.world.level;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.registry.ForgeRegistries;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.surfacebuilder.MaterialRules;

/**
 * For the two original single-world presets only. Their shared base density is
 * also used by the engineered cities, so wrap the concrete router instead of
 * changing that base. The native generator writes and saves the blocks once.
 */
record LegacyHaloTerrain(DensityFunction terrain) implements DensityFunction.Base {
    private static final MapCodec<LegacyHaloTerrain> CODEC = DensityFunction.FUNCTION_CODEC
            .fieldOf("terrain").xmap(LegacyHaloTerrain::new, LegacyHaloTerrain::terrain);
    private static final CodecHolder<LegacyHaloTerrain> HOLDER = CodecHolder.of(CODEC);

    static void register() {
        var id = Identifier.of(DescentMod.MOD_ID, "legacy_halo");
        ForgeRegistries.register(Registries.DENSITY_FUNCTION_TYPE, id, CODEC);
        ForgeRegistries.register(Registries.MATERIAL_RULE, id, Deck.CODEC);
    }

    @Override public double sample(NoisePos pos) {
        int y = pos.blockY();
        // The original Continuum router is vacuum across this entire band.
        if (inBand(y) && EarthHalo.legacyReserve(pos.blockX(), y, pos.blockZ())) return 1;
        return terrain.sample(pos);
    }

    private static boolean inBand(int y) {
        int u = y - EarthHalo.LEGACY_DECK_Y;
        return u >= -EarthHalo.WIDTH / 2 - 16 && u < EarthHalo.WIDTH / 2 + 16;
    }

    @Override public DensityFunction apply(DensityFunctionVisitor visitor) {
        return visitor.apply(new LegacyHaloTerrain(terrain.apply(visitor)));
    }

    @Override public double minValue() { return terrain.minValue(); }
    @Override public double maxValue() { return Math.max(1, terrain.maxValue()); }
    @Override public CodecHolder<LegacyHaloTerrain> getCodecHolder() { return HOLDER; }

    private static final class Deck extends MaterialRules implements MaterialRules.MaterialRule {
        private static final MapCodec<Deck> CODEC = MapCodec.unit(new Deck());
        private static final CodecHolder<Deck> HOLDER = CodecHolder.of(CODEC);

        @Override public CodecHolder<Deck> codec() { return HOLDER; }
        @Override public BlockStateRule apply(MaterialRuleContext context) {
            return (x, y, z) -> inBand(y) ? EarthHalo.legacyMaterial(x, y, z) : null;
        }
    }
}
