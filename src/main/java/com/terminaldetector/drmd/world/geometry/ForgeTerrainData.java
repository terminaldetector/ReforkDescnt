package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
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

    public static HybridTerrain.Data at(BlockView view, BlockPos pos) {
        var manager = view.getModelDataManager();
        if (manager != null) return read(manager.getAt(pos));
        // Server collision and views without a model-data manager must not load a new chunk.
        return view.getExistingBlockEntity(pos) instanceof CarvedBlockEntity block
                ? read(block.getModelData()) : null;
    }
}
