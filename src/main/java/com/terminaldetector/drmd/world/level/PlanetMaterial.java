package com.terminaldetector.drmd.world.level;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.forge.registry.ForgeRegistries;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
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
        var babel=BabelComplex.site(scale,coastSeed);
        return (x,y,z) -> material(x,y,z,coastSeed,babel);
    }

    private BlockState material(int x,int y,int z,long coastSeed,BabelComplex.Site babel) {
        if (LunarTransferRoute.transferSpace(scale,y)) {
            var route = LunarTransferRoute.of(scale);
            return route.inFootprint(x,y,z) ? babelBlock(route.cell(x,y,z)) : null;
        }
        if (y >= ContinuumAltitudeProfile.MOON_BASE_Y) return lunar(x,y,z);
        if (EarthHalo.candidate(scale,x,y,z)) return EarthHalo.sample(scale,x,y,z);
        if (TechCity.candidate(x,y,z)) {
            var cell=TechCity.cell(x,y,z);
            if (cell!=null) return TechCityPalette.state(cell);
            // At the density interpolation margin, restore the natural skyline
            // including the seeded coast rather than leaving a wall of stone.
            double depth=scale.depth(x,y,z);
            if (depth < -48 || depth < PlanetCoast.SEA_DEPTH
                    && depth+PlanetCoast.height(scale,x,y,z,depth,coastSeed)<0)
                return Blocks.AIR.getDefaultState();
        }
        if (CoastStation.candidate(x,y,z)) {
            var cell = CoastStation.sample(x,y,z);
            if (cell != null) return cell;
            // Restore the seeded waterline, seabed and open sky between
            // piles and reflector ribs. The lattice reservation is temporary.
            double depth = scale.depth(x,y,z);
            if (depth < -48 || depth < PlanetCoast.SEA_DEPTH
                    && depth + PlanetCoast.height(scale,x,y,z,depth,coastSeed) < 0)
                return Blocks.AIR.getDefaultState();
        }
        var settlement=DistrictSettlement.near(scale,x,y,z);
        if(settlement!=null) return babelBlock(settlement.cell(x,y,z));
        // Clear the interpolation halo where the terrace meets the open air.
        if(y>72 && y<=144 && x>=50 && x<=222 && z>=34 && z<=174)
            return Blocks.AIR.getDefaultState();
        if (BabelComplex.candidate(x,y,z) && Math.abs(x-babel.x())<=768) {
            var cell=babel.cell(x,y,z);
            if (cell!=null) return babelBlock(cell);
            // Remove any extra stone from the interpolation halo along the
            // coastal ramp. Outside the ramp, keep the same natural shoreline.
            double depth=scale.depth(x,y,z);
            if (depth < -48 || depth < PlanetCoast.SEA_DEPTH
                    && depth + PlanetCoast.height(scale,x,y,z,depth,coastSeed) < 0)
                return Blocks.AIR.getDefaultState();
        }
        if (y >= ContinuumTerrain.SURFACE_LIMIT_Y) return null;
        double wall = PlanetGeology.passage(scale,x,y,z);
        // A positive lattice sample at a settlement boundary must not leave
        // a one-block stone curtain across either flight corridor.
        if (wall < -4) return Blocks.AIR.getDefaultState();
        if (wall <= 4) return lining(scale,x,y,z);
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

    static BlockState babelBlock(BabelComplex.Cell cell) {
        return switch (cell) {
            case AIR -> Blocks.AIR.getDefaultState();
            case ROCK -> Blocks.STONE.getDefaultState();
            case ICE -> Blocks.PACKED_ICE.getDefaultState();
            case FRAME -> Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
            case SHELL -> Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
            case DECK -> Blocks.SMOOTH_STONE.getDefaultState();
            case PANEL -> Blocks.WAXED_CUT_COPPER.getDefaultState();
            case GLASS -> Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState();
            case RIB -> Blocks.IRON_BLOCK.getDefaultState();
            case POWER -> Blocks.REDSTONE_BLOCK.getDefaultState();
            case INDICATOR -> Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true);
            case LIGHT -> Blocks.SEA_LANTERN.getDefaultState();
            case GUIDE -> Blocks.CYAN_CONCRETE.getDefaultState();
            case HAZARD -> Blocks.YELLOW_CONCRETE.getDefaultState();
            case COOLANT -> Blocks.DARK_PRISMARINE.getDefaultState();
            case WORKBENCH -> Blocks.CRAFTING_TABLE.getDefaultState();
            case SERVICE -> Blocks.SMITHING_TABLE.getDefaultState();
            case HERALD -> ModWorldBlocks.ENCLAVE_HERALD.getDefaultState();
            case COVER -> Blocks.CRACKED_DEEPSLATE_TILES.getDefaultState();
            case WORKSHOP_CONTROL -> Blocks.CHISELED_POLISHED_BLACKSTONE.getDefaultState();
            case WORKSHOP_FEED -> Blocks.REDSTONE_BLOCK.getDefaultState();
            case FORGE -> Blocks.BLAST_FURNACE.getDefaultState();
            case TERMINAL -> ModBlocks.BABEL_TERMINAL.getDefaultState();
            case RELAY -> ModBlocks.BABEL_RELAY.getDefaultState();
            case LIFT -> ModBlocks.BABEL_LIFT.getDefaultState();
            case STAIR_NORTH -> Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING, Direction.NORTH);
            case STAIR_SOUTH -> Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING, Direction.SOUTH);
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
        }
        if (LunarDistricts.nearby(x,y,z,scale.moonCenterY())) {
            var district=LunarDistricts.of(scale).material(x,y,z,scale.moonCenterY());
            if (district!=null) return district;
        }
        if (Math.abs(dx)<=112 && Math.abs(dz)<=112) {
            double wall = ArchonMoon.polarWall(x,y,z,scale.moonCenterY());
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
