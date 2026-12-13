package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.compat.SkySectionIndex;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyLightStorage.class)
public abstract class SkySectionIndexMixin implements SkySectionIndex.Access {
    @Unique private SkySectionIndex drmd$columns;
    @Shadow protected abstract int getMinSectionY();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void drmd$setup(ChunkProvider provider, CallbackInfo ci) {
        var world = provider.getWorld();
        if (world != null && world.countVerticalSections() > 16_384) drmd$columns = new SkySectionIndex();
    }

    @Inject(method = "onLoadSection", at = @At("HEAD"))
    private void drmd$add(long section, CallbackInfo ci) {
        if (drmd$columns != null) drmd$columns.add(section);
    }

    @Inject(method = "onUnloadSection", at = @At("HEAD"))
    private void drmd$remove(long section, CallbackInfo ci) {
        if (drmd$columns != null) drmd$columns.remove(section);
    }

    public SkySectionIndex drmd$skyColumns() { return drmd$columns; }
    public int drmd$skyMinimum() { return getMinSectionY(); }
}
