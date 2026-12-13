package com.terminaldetector.drmd.client.render.terrain;

import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.render.model.WeightedBakedModel;

/** Exact types only. A subclass may own connected textures, instancing or custom ModelData. */
final class HybridModelPolicy {
    private HybridModelPolicy() {}

    static boolean standard(Class<?> type) {
        // Forge's ordinary weighted JSON variants implement IDynamicBakedModel too.
        return type==BasicBakedModel.class || type==WeightedBakedModel.class;
    }
}
