package com.terminaldetector.drmd.cubic.mixin;

import dev.fallingcloud.bettercubicchunks.BetterCubicChunks;
import dev.fallingcloud.bettercubicchunks.core.CubePos;
import dev.fallingcloud.bettercubicchunks.server.ICubicServerLevel;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Consumer;

/**
 * Vanilla tracks a column. BCC can unload the ground but keep the same column
 * while climbing. Only deliver block deltas to recipients of the base cube.
 * The first full payload (also after re-entry) contains the current states
 * and block entities. No client replay queue, chunk lookup or new ticket.
 */
@Mixin(value = ChunkHolder.class, remap = false)
public abstract class CubeBroadcastMixin {
    @Unique private static final boolean drmd$traceDeltas = Boolean.getBoolean("drmd.test.deltaSync");
    @Unique private static int drmd$traceCount;

    @Redirect(method = "broadcast(Ljava/util/List;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"),
            require = 1, allow = 1)
    private void drmd$broadcastResident(List<ServerPlayer> recipients, Consumer<ServerPlayer> send,
                                        List<ServerPlayer> original, Packet<?> packet) {
        long key;
        if (packet instanceof SectionUpdateAccess multi) {
            var section = multi.drmd$section();
            key = CubePos.asLong(section.x(), section.y(), section.z());
        } else if (packet instanceof ClientboundBlockUpdatePacket single) {
            var pos = single.getPos();
            key = CubePos.ofBlock(pos.getX(), pos.getY(), pos.getZ());
        } else if (packet instanceof ClientboundBlockEntityDataPacket blockEntity) {
            var pos = blockEntity.getPos();
            key = CubePos.ofBlock(pos.getX(), pos.getY(), pos.getZ());
        } else {
            recipients.forEach(send);
            return;
        }

        for (ServerPlayer player : recipients) {
            var cubic = ((ICubicServerLevel) player.serverLevel()).bcc$cubic();
            if (cubic != null) {
                var sender = cubic.sender(player);
                if (sender == null || !((CubeSenderAccess)(Object)sender).drmd$sentCubes().contains(key)) {
                    if (drmd$traceDeltas && drmd$traceCount++ < 16)
                        BetterCubicChunks.LOGGER.info("CUBIC_DELTA_SKIP {} {}", CubePos.toString(key), packet.getClass().getSimpleName());
                    continue;
                }
            }
            send.accept(player);
        }
    }
}
