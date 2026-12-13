package com.terminaldetector.drmd.client.render.terrain;

import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.render.model.WeightedBakedModel;
import net.minecraft.client.render.model.MultipartBakedModel;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.IDynamicBakedModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HybridModelPolicyTest {
    private static class CustomWeighted extends WeightedBakedModel {
        CustomWeighted() { super(java.util.List.of()); }
    }

    @Test void preserveVanillaWeightedVariantsButLeaveForeignGeometryAndDataUntouched() {
        assertTrue(HybridModelPolicy.standard(BasicBakedModel.class));
        assertTrue(HybridModelPolicy.standard(WeightedBakedModel.class));
        assertFalse(HybridModelPolicy.standard(CustomWeighted.class));
        assertFalse(HybridModelPolicy.standard(BakedModelWrapper.class));
        assertFalse(HybridModelPolicy.standard(MultipartBakedModel.class));
        assertFalse(HybridModelPolicy.standard(IDynamicBakedModel.class));
    }
}
