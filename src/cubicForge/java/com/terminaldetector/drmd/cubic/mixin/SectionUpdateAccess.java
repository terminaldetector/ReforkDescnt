package com.terminaldetector.drmd.cubic.mixin;

import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientboundSectionBlocksUpdatePacket.class, remap = false)
public interface SectionUpdateAccess {
    @Accessor("sectionPos") SectionPos drmd$section();
}
