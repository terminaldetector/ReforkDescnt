package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.config.ModLanguage;
import net.minecraft.client.resource.language.TranslationStorage;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/** Select the mod's resource stack at language load time, never in the HUD or text lookup path. */
@Mixin(TranslationStorage.class)
public abstract class UngravityLanguageMixin {
    @WrapOperation(method = "load(Lnet/minecraft/resource/ResourceManager;Ljava/util/List;Z)Lnet/minecraft/client/resource/language/TranslationStorage;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/resource/ResourceManager;getAllResources(Lnet/minecraft/util/Identifier;)Ljava/util/List;"))
    private static List<Resource> drmd$language(ResourceManager manager, Identifier id,
                                                  Operation<List<Resource>> original) {
        if (!"drmd".equals(id.getNamespace())) return original.call(manager, id);
        DescentConfig.load();
        var language = DescentConfig.language;
        if (language == ModLanguage.AUTO) return original.call(manager, id);

        // Vanilla always requests English first, even for another UI locale. Load the pinned
        // dictionary on top of that fallback once, preserving pack order within each language.
        if (!id.getPath().equals("lang/en_us.json")) return List.of();
        var english = original.call(manager, id);
        if (language == ModLanguage.ENGLISH) return english;
        var stack = new ArrayList<>(english);
        stack.addAll(original.call(manager, Identifier.of("drmd", "lang/" + language.code + ".json")));
        return stack;
    }
}
