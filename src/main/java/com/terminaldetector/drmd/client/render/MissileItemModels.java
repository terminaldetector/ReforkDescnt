package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.weapon.projectile.MissileAppearance;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Keeps the baked inventory image and the shared physical missile mesh in separate render contexts. */
public final class MissileItemModels {
    private static final Map<Identifier, Identifier> HELD_MODELS = new HashMap<>();
    private static final Map<Identifier, MissileAppearance> APPEARANCES = new HashMap<>();

    private MissileItemModels() {}

    static void register() {
        for (var appearance : MissileAppearance.values()) {
            Identifier itemId = Identifier.of("drmd", appearance.itemPath());
            Identifier held = Identifier.of("drmd", "item/missile_held/" + appearance.itemPath());
            HELD_MODELS.put(itemId, held);
            APPEARANCES.put(held, appearance);
            ColorProviderRegistry.ITEM.register((stack, tintIndex) -> tintIndex == 0 ? 0xff000000 | appearance.rgb() : -1,
                    Registries.ITEM.get(itemId));
        }
        ModelLoadingPlugin.register(plugin -> {
            plugin.addModels(APPEARANCES.keySet());
            plugin.modifyModelAfterBake().register((model, context) -> {
                var appearance = APPEARANCES.get(context.resourceId());
                if (model == null || appearance == null) return model;
                var sprite = model.getParticleSprite();
                // The missile has only unculled faces. BasicBakedModel still expects a list per direction.
                var culled = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
                for (Direction side : Direction.values()) culled.put(side, List.of());
                return new BasicBakedModel(MissileMesh.bakeItem(sprite, appearance), culled, false, true, true,
                        sprite, model.getTransformation(), model.getOverrides());
            });
        });
    }

    public static BakedModel forPresentation(ItemStack stack, ModelTransformationMode mode, BakedModel fallback) {
        if (mode == ModelTransformationMode.GUI || stack.isEmpty()) return fallback;
        Identifier id = HELD_MODELS.get(Registries.ITEM.getId(stack.getItem()));
        if (id == null) return fallback;
        var manager = MinecraftClient.getInstance().getBakedModelManager();
        var model = manager.getModel(id);
        return model == null || model == manager.getMissingModel() ? fallback : model;
    }
}
