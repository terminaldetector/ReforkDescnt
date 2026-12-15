package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;

/** Immutable attachment shared by the Forge chunk compiler, water tessellation and collision. */
public final class ForgeTerrainData {
    private static final ModelProperty<HybridTerrain.Data> CARVED = new ModelProperty<>();

    private ForgeTerrainData() {}

    public static ModelData pack(HybridTerrain.Data terrain) {
        return ModelData.builder().with(CARVED, terrain).build();
    }

    public static HybridTerrain.Data read(ModelData data) {
        return data == null ? null : data.get(CARVED);
    }

    /** A WorldChunk masks X/Z to 0..15 on every read. At an edge it would otherwise
     * read an unrelated block on its opposite side. A live World may instead ask
     * for a ticket. Use only resident XYZ sections, preserving render workers'
     * immutable regions and moving bodies' own block views. */
    static TerrainHalo<BlockView> halo(BlockView view, BlockPos pos) {
        if (!(view instanceof WorldChunk || view instanceof World)
                || !TerrainHalo.crosses(pos.getX(), pos.getY(), pos.getZ())
                || view instanceof HybridTerrain.LocalCuts || HybridOwnership.virtualAssembly(view)) return null;
        World level = view instanceof WorldChunk column ? column.getWorld() : (World) view;
        if (level != view && HybridOwnership.virtualAssembly(level)) return null;
        return new TerrainHalo<>(pos.getX(), pos.getY(), pos.getZ(), view, (x, y, z) -> {
            var cube = new D6ChunkPos(x, y, z);
            if (!CubicAvailability.withinHeight(level, cube)) return EmptyBlockView.INSTANCE;
            return CubicAvailability.fullColumnAt(level, cube);
        });
    }

    public static HybridTerrain.Data at(BlockView view, BlockPos pos) {
        // A raw WorldChunk does not provide the chunk compiler's ModelData snapshot.
        // Read its own live attachment only during the synchronous collision capture.
        if (view instanceof WorldChunk column) {
            if (column.getPos().x != (pos.getX() >> 4) || column.getPos().z != (pos.getZ() >> 4)
                    || !CubicAvailability.onWorldThread(column.getWorld())) return null;
            return column.getBlockEntity(pos, WorldChunk.CreationType.CHECK) instanceof CarvedBlockEntity carved
                    ? read(carved.getModelData()) : null;
        }
        var manager = view.getModelDataManager();
        if (manager != null) return read(manager.getAt(pos));
        // Server collision and views without a model-data manager must not load a new chunk.
        return view.getExistingBlockEntity(pos) instanceof CarvedBlockEntity block
                ? read(block.getModelData()) : null;
    }
}
