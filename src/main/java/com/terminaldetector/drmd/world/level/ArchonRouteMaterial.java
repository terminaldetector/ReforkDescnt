package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.DescentMod;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.surfacebuilder.MaterialRules;

/** The native material rule receives absolute XYZ, including inside the cubic generator's surface window. */
public final class ArchonRouteMaterial extends MaterialRules implements MaterialRules.MaterialRule {
    private static final ArchonRouteMaterial INSTANCE = new ArchonRouteMaterial();
    private static final MapCodec<ArchonRouteMaterial> CODEC = MapCodec.unit(INSTANCE);
    private static final CodecHolder<ArchonRouteMaterial> HOLDER = CodecHolder.of(CODEC);

    private ArchonRouteMaterial() {}

    static void register() {
        ForgeRegistries.register(Registries.MATERIAL_RULE, Identifier.of(DescentMod.MOD_ID, "archon_route"), CODEC);
    }

    @Override public CodecHolder<ArchonRouteMaterial> codec() { return HOLDER; }

    @Override
    public BlockStateRule apply(MaterialRuleContext context) {
        return ArchonRouteMaterial::lining;
    }

    private static BlockState lining(int x, int y, int z) {
        int dx = x - ArchonMoon.CENTER_X, dz = z - ArchonMoon.CENTER_Z;
        if (ArchonReactor.hatchCell(x, y, z)) return Blocks.CRACKED_DEEPSLATE_TILES.getDefaultState();
        if (Math.abs(dx) > 105 || Math.abs(dz) > 105 || y > ArchonMoon.CENTER_Y + 42
                || y < ContinuumAltitudeProfile.MOON_BASE_Y) return null;
        if (ArchonReactor.nodeAt(x, y, z) >= 0) {
            return com.terminaldetector.drmd.entity.ModWorldBlocks.UNSTABLE_REACTOR.getDefaultState();
        }
        double wall = ArchonMoon.routeWall(x, y, z);
        // Include the few blocks where lattice interpolation rounds an inside corner.
        if (wall < -4 || wall > 5) return null;
        int tier = Math.floorMod(y - ContinuumAltitudeProfile.MOON_BASE_Y, 128);
        if (tier >= 14 && tier <= 17 && ((Math.abs(dx) <= 1 && dz > 0) || (Math.abs(dz) <= 1 && dx > 0))) {
            return Blocks.SEA_LANTERN.getDefaultState();
        }
        if (tier < 5) return Blocks.CHISELED_STONE_BRICKS.getDefaultState();
        return Blocks.DEEPSLATE_TILES.getDefaultState();
    }
}
