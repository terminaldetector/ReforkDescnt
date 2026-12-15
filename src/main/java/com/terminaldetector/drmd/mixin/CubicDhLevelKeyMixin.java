package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** DH uses the seed hash for all overworld generators on a dedicated server.
 * Change only that default token, before DH applies the length limit and adds
 * its dimension suffix. Preserve explicit server keys and the real biome hash. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper_neoforge", remap = false)
public abstract class CubicDhLevelKeyMixin {
    @Shadow(remap = false) @Final private ServerWorld level;

    @ModifyExpressionValue(method = "createKeyedLevelDimensionName", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/common/wrappers/world/ServerLevelWrapper_neoforge;getHashedSeedEncoded()Ljava/lang/String;"),
            require = 0, remap = false)
    private String drmd$separateTerrain(String hash) {
        return WorldGenerationProfile.terrainKey(level,hash);
    }
}
