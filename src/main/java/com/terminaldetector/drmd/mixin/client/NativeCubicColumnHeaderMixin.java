package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.client.render.terrain.CubicColumnHeader;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WorldChunk.class)
public abstract class NativeCubicColumnHeaderMixin {
    @Unique private static final ChunkSection[] drmd$emptyHeader = new ChunkSection[0];

    // Only change the decoder's loop input. The actual column, heightmaps,
    // block entities, light and subsequent cube packets keep their normal paths.
    @ModifyExpressionValue(method = "loadFromPacket", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/chunk/WorldChunk;sectionArray:[Lnet/minecraft/world/chunk/ChunkSection;"),
            require = 0, allow = 1)
    private ChunkSection[] drmd$emptyColumn(ChunkSection[] sections, PacketByteBuf packet) {
        return CubicColumnHeader.consume(packet, sections) ? drmd$emptyHeader : sections;
    }
}
