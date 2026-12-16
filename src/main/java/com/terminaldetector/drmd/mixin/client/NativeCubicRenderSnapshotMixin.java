package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.client.render.terrain.CubicColumnHeader;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.render.chunk.RenderedChunk")
public abstract class NativeCubicRenderSnapshotMixin {
    @Shadow @Final @Mutable private List<PalettedContainer<BlockState>> blockStateContainers;
    @Unique private static final ChunkSection[] drmd$emptySnapshot = new ChunkSection[0];
    @Unique private List<PalettedContainer<BlockState>> drmd$pendingSnapshot;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/WorldChunk;getSectionArray()[Lnet/minecraft/world/chunk/ChunkSection;"),
            require = 0, allow = 1)
    private ChunkSection[] drmd$copyPalettes(ChunkSection[] sections, @Local(argsOnly=true) WorldChunk chunk) {
        drmd$pendingSnapshot = CubicColumnHeader.snapshot(chunk,sections);
        return drmd$pendingSnapshot == null ? sections : drmd$emptySnapshot;
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void drmd$publishPalettes(WorldChunk chunk, CallbackInfo ci) {
        if (drmd$pendingSnapshot != null) {
            blockStateContainers = drmd$pendingSnapshot;
            drmd$pendingSnapshot = null;
        }
    }
}
