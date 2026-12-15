package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import static com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;

/** Synced block tags refine surface response after provenance has been checked.
 * No tag grants permission to edit a material or take over a machine's mesh. */
public final class SurfaceMaterials {
    public static final TagKey<Block> DIRECT_VOXEL = tag("direct_voxel");
    public static final TagKey<Block> SCULPTABLE = tag("sculptable");

    private SurfaceMaterials() {}

    private static TagKey<Block> tag(String path) {
        return TagKey.of(RegistryKeys.BLOCK, Identifier.of("drmd", "hybrid/" + path));
    }

    /** Called only for eligible rigid cuts with a supported sprite and no fluid. */
    public static boolean directVoxel(BlockState source) {
        return source.isIn(DIRECT_VOXEL);
    }

    public static Relief relief(BlockState source) {
        if (source.getBlock() instanceof LeavesBlock) return Relief.CANOPY;
        float hardness = source.getHardness(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
        return Relief.forHardness(hardness, source.isIn(SCULPTABLE));
    }

    // The dimension type is synchronized before chunks arrive. No global climate
    // setting or graphics preference can move a server collision surface.
    static boolean extreme(BlockView view) {
        if (view instanceof WorldChunk column) view = column.getWorld();
        return view instanceof World world && !(view instanceof HybridTerrain.LocalCuts)
                && !HybridOwnership.virtualAssembly(view) && PlanetScale.of(world) == PlanetScale.EXTREME;
    }
}
