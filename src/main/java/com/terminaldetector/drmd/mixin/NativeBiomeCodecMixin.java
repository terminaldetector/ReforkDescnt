package com.terminaldetector.drmd.mixin;

import com.mojang.serialization.Codec;
import net.minecraft.registry.Registry;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.ref.WeakReference;
import java.util.Map;

/** Reuse only the provider's immutable codec for the same registry identity.
 * The registry and the codec closing over it must both be collectible. */
@Pseudo
@Mixin(targets="dev.fallingcloud.bettercubicchunks.server.storage.CubeSerializer",remap=false)
public abstract class NativeBiomeCodecMixin {
    @Unique private static volatile Map.Entry<WeakReference<Registry<Biome>>, WeakReference<Codec<?>>> drmd$cachedBiomeCodec;

    @Inject(method="biomeCodec",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private static void drmd$reuseCodec(Registry<Biome> registry, CallbackInfoReturnable<Codec<?>> ci) {
        var cached = drmd$cachedBiomeCodec;
        if (cached == null || cached.getKey().get() != registry) return;
        var codec = cached.getValue().get();
        if (codec != null) ci.setReturnValue(codec);
    }

    @Inject(method="biomeCodec",at=@At("RETURN"),require=0,remap=false)
    private static void drmd$publishCodec(Registry<Biome> registry, CallbackInfoReturnable<Codec<?>> ci) {
        var codec = ci.getReturnValue();
        if (codec != null) drmd$cachedBiomeCodec = Map.entry(new WeakReference<>(registry), new WeakReference<>(codec));
    }
}
