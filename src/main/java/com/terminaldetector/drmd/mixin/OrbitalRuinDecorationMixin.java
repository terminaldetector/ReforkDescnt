package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.level.OrbitalRuinStore;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkGenerator.class)
public abstract class OrbitalRuinDecorationMixin {
    @Inject(method="generateFeatures", at=@At("RETURN"))
    private void drmd$decorateOrbitalDock(StructureWorldAccess region, Chunk chunk, StructureAccessor structures, CallbackInfo ci) {
        OrbitalRuinStore.decorate(region, chunk.getPos());
    }
}
