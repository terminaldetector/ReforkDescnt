package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.compat.SparseLightSections;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.BitSet;

@Mixin(LightData.class)
public abstract class SparseLightPacketMixin {
    // Only the loop test. LightData still selects and serializes each layer independently.
    @ModifyVariable(method = "<init>(Lnet/minecraft/util/math/ChunkPos;Lnet/minecraft/world/chunk/light/LightingProvider;Ljava/util/BitSet;Ljava/util/BitSet;)V",
            at = @At(value = "LOAD", ordinal = 0), index = 5, require = 1, allow = 1)
    private int drmd$nextLightSection(int index, ChunkPos pos, LightingProvider lighting, BitSet sky, BitSet block) {
        return SparseLightSections.next(index, sky, block);
    }
}
