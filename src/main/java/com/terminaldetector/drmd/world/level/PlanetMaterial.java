package com.terminaldetector.drmd.world.level;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.forge.registry.ForgeRegistries;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.surfacebuilder.MaterialRules;

/** BCC's surface context supplies absolute positions, including negative cube coordinates. */
final class PlanetMaterial extends MaterialRules implements MaterialRules.MaterialRule {
    static final Codec<PlanetScale> SCALE = Codec.STRING.comapFlatMap(id -> {
        for (var scale : PlanetScale.values()) if (scale.id().equals(id)) return DataResult.success(scale);
        return DataResult.error(() -> "Unknown planet scale " + id);
    }, PlanetScale::id);
    private static final MapCodec<PlanetMaterial> CODEC = SCALE.fieldOf("scale")
            .xmap(PlanetMaterial::new, rule -> rule.scale);
    private static final CodecHolder<PlanetMaterial> HOLDER = CodecHolder.of(CODEC);
    private final PlanetScale scale;

    private PlanetMaterial(PlanetScale scale) { this.scale = scale; }
    static void register() {
        ForgeRegistries.register(Registries.MATERIAL_RULE, Identifier.of(DescentMod.MOD_ID, "planet_material"), CODEC);
    }
    @Override public CodecHolder<PlanetMaterial> codec() { return HOLDER; }
    @Override public BlockStateRule apply(MaterialRuleContext context) {
        long coastSeed=PlanetCoast.seed(context);
        return (x,y,z) -> material(x,y,z,coastSeed);
    }

    private BlockState material(int x,int y,int z,long coastSeed) {
        if (y >= ContinuumAltitudeProfile.MOON_BASE_Y) return lunar(x,y,z);
        if (y >= ContinuumTerrain.SURFACE_LIMIT_Y) return null;
        double wall = PlanetGeology.passage(scale,x,y,z);
        if (wall >= -4 && wall <= 4) return lining(scale,x,y,z);
        double depth = scale.depth(x,y,z);
        if (depth >= -48 && depth < 54) return PlanetCoast.material(scale,x,y,z,depth,coastSeed);
        if (y > -64 && Math.abs(x) <= 512 && Math.abs(z) <= 512) return null;
        return switch (PlanetGeology.zone(scale,depth)) {
            case SURFACE -> (depth < 6 ? Blocks.ANDESITE : Blocks.STONE).getDefaultState();
            case INDUSTRY -> Blocks.TUFF.getDefaultState();
            case RESEARCH -> Blocks.DEEPSLATE.getDefaultState();
            case FORTRESS -> Blocks.BLACKSTONE.getDefaultState();
            case ENERGY -> Blocks.SMOOTH_BASALT.getDefaultState();
            case CORE -> Blocks.OBSIDIAN.getDefaultState();
        };
    }

    static BlockState lining(PlanetScale scale,int x,int y,int z) {
        return switch (PlanetInfrastructure.marking(scale,x,y,z)) {
            case POWER_CELL -> Blocks.REDSTONE_BLOCK.getDefaultState();
            // Noise generation writes quietly. Adjacent lamps start powered, then
            // vanilla redstone handles removing or repairing the physical source.
            case INDICATOR -> Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true);
            case CACHE -> Blocks.WAXED_CUT_COPPER.getDefaultState();
            case BEZEL -> Blocks.IRON_BLOCK.getDefaultState();
            case LAMP -> Blocks.SEA_LANTERN.getDefaultState();
            case CABLE -> Blocks.WAXED_COPPER_BLOCK.getDefaultState();
            case RIB -> Blocks.CHISELED_DEEPSLATE.getDefaultState();
            case WALL -> Blocks.DEEPSLATE_TILES.getDefaultState();
            case GREEN -> Blocks.LIME_CONCRETE.getDefaultState();
            case ORANGE -> Blocks.ORANGE_CONCRETE.getDefaultState();
            case CYAN -> Blocks.CYAN_CONCRETE.getDefaultState();
            case RED -> Blocks.RED_CONCRETE.getDefaultState();
            case YELLOW, HAZARD -> Blocks.YELLOW_CONCRETE.getDefaultState();
            case PURPLE -> Blocks.PURPLE_CONCRETE.getDefaultState();
        };
    }

    private BlockState lunar(int x,int y,int z) {
        int dx = x - ArchonMoon.CENTER_X, dz = z - ArchonMoon.CENTER_Z;
        if (Math.abs(dx)<=112 && Math.abs(dz)<=112) {
            int legacyY = y - scale.moonCenterY() + ArchonMoon.CENTER_Y;
            if (ArchonReactor.hatchCell(x,legacyY,z)) return Blocks.CRACKED_DEEPSLATE_TILES.getDefaultState();
            if (ArchonReactor.nodeAt(scale,x,y,z)>=0) return ModWorldBlocks.UNSTABLE_REACTOR.getDefaultState();
            double wall = ArchonMoon.routeWall(x,y,z,scale.moonCenterY());
            if (wall>=-4 && wall<=5) {
                int tier = Math.floorMod(y-ContinuumAltitudeProfile.MOON_BASE_Y,128);
                if (tier>=14 && tier<=17 && (Math.abs(dx)<=1 || Math.abs(dz)<=1))
                    return Blocks.SEA_LANTERN.getDefaultState();
                return (tier<5 ? Blocks.CHISELED_STONE_BRICKS : Blocks.DEEPSLATE_TILES).getDefaultState();
            }
        }
        return switch (scale.moonLayer(x,y,z)) {
            case CRUST -> Blocks.TUFF.getDefaultState();
            case LOGISTICS -> Blocks.STONE.getDefaultState();
            case INDUSTRY -> Blocks.BASALT.getDefaultState();
            case RESEARCH -> Blocks.CALCITE.getDefaultState();
            case COMMAND -> Blocks.POLISHED_DEEPSLATE.getDefaultState();
            case SHIELD -> Blocks.OBSIDIAN.getDefaultState();
            case REACTOR -> Blocks.DEEPSLATE_TILES.getDefaultState();
            case SPACE -> null;
        };
    }
}
