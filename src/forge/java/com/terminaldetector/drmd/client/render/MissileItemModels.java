package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.forge.client.model.ForgeModels;
import com.terminaldetector.drmd.forge.client.rendering.v1.ColorProviderRegistry;
import com.terminaldetector.drmd.weapon.projectile.MissileAppearance;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraftforge.client.RenderTypeGroup;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Keep inventory icons separate from the Forge-held mesh, including after a resource reload. */
public final class MissileItemModels {
    private static final Map<Identifier, ModelIdentifier> HELD_MODELS = new HashMap<>();
    private static final Map<ModelIdentifier, MissileAppearance> APPEARANCES = new HashMap<>();

    private MissileItemModels() {}

    static void register() {
        for (var appearance : MissileAppearance.values()) {
            var item = Identifier.of("drmd", appearance.itemPath());
            var held = new ModelIdentifier(Identifier.of("drmd", "item/missile_held/" + appearance.itemPath()), "standalone");
            HELD_MODELS.put(item, held);
            APPEARANCES.put(held, appearance);
            ColorProviderRegistry.ITEM.register((stack, tintIndex) -> tintIndex == 0 ? 0xff000000 | appearance.rgb() : -1,
                    Registries.ITEM.get(item));
        }
        ForgeModels.addModels(event -> APPEARANCES.keySet().forEach(event::register));
        ForgeModels.onBake(event -> APPEARANCES.forEach((id, appearance) ->
                event.getModels().computeIfPresent(id, (key, model) -> {
                    var sprite = model.getParticleSprite();
                    var culled = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
                    for (Direction side : Direction.values()) culled.put(side, List.of());
                    return new BasicBakedModel(MissileMesh.bakeItem(sprite, appearance), culled, false, true, true,
                            sprite, model.getTransformation(), model.getOverrides(), RenderTypeGroup.EMPTY, RenderTypeGroup.EMPTY);
                })));
    }

    public static BakedModel forPresentation(ItemStack stack, ModelTransformationMode mode, BakedModel fallback) {
        if (mode == ModelTransformationMode.GUI || stack.isEmpty()) return fallback;
        var id = HELD_MODELS.get(Registries.ITEM.getId(stack.getItem()));
        if (id == null) return fallback;
        var manager = MinecraftClient.getInstance().getBakedModelManager();
        var model = manager.getModel(id);
        return model == null || model == manager.getMissingModel() ? fallback : model;
    }
}
