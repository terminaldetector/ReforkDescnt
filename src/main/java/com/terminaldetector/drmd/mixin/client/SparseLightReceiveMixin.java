package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.world.compat.SparseLightSections;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.BitSet;
import java.util.Iterator;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class SparseLightReceiveMixin {
    // Empty-section bits must also be visited even though they consume no nibble array.
    @ModifyVariable(method = "updateLighting", at = @At(value = "LOAD", ordinal = 0),
            index = 8, require = 1, allow = 1)
    private int drmd$nextReceivedLightSection(int index, int x, int z, LightingProvider lighting,
            LightType layer, BitSet initialized, BitSet empty, Iterator<byte[]> nibbles) {
        return SparseLightSections.next(index, initialized, empty);
    }
}
