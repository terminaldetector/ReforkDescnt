package com.terminaldetector.drmd.cubic.mixin;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ViewArea.class, remap = false)
public interface ViewAreaAccess {
    @Invoker("getRenderSectionAt") RenderSection drmd$sectionAt(BlockPos position);
}
