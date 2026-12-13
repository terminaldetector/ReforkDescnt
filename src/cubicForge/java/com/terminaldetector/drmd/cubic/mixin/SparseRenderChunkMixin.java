package com.terminaldetector.drmd.cubic.mixin;

import com.terminaldetector.drmd.cubic.SparsePaletteSnapshot;
import dev.fallingcloud.bettercubicchunks.chunk.ICubicColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Preserve RenderChunk's block entities and debug mode, changing only the palette list. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.RenderChunk", remap = false)
public abstract class SparseRenderChunkMixin {
    @Shadow @Final @Mutable private List<PalettedContainer<BlockState>> sections;
    @Unique private static final LevelChunkSection[] drmd$empty = new LevelChunkSection[0];

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/chunk/LevelChunk;getSections()[Lnet/minecraft/world/level/chunk/LevelChunkSection;"),
            require = 1)
    private static LevelChunkSection[] drmd$skipDenseCopy(LevelChunk chunk) {
        var array = chunk.getSections();
        if (array.length > 4096 && ((ICubicColumn) chunk).bcc$state() != null) return drmd$empty;
        return array;
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void drmd$copyPalettes(LevelChunk chunk, CallbackInfo ci) {
        // EmptyLevelChunk uses a null list and never enters the redirected call.
        if (sections == null || !sections.isEmpty()) return;
        var state = ((ICubicColumn) chunk).bcc$state();
        if (state != null && state.sectionCount() > 4096) sections = new SparsePaletteSnapshot(chunk.getSections(), state);
    }
}
