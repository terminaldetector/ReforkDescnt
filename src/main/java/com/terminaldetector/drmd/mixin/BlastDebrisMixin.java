package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.pickup.BlastBlockDrops;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerWorld.class)
public abstract class BlastDebrisMixin {
    /** Only coalesce the audiovisual break packet. Block updates and game events still go through. */
    @Inject(method = "syncWorldEvent(Lnet/minecraft/entity/player/PlayerEntity;ILnet/minecraft/util/math/BlockPos;I)V",
            at = @At("HEAD"), cancellable = true)
    private void drmd$blastDebris(PlayerEntity except, int event, BlockPos pos, int data, CallbackInfo ci) {
        if (event == WorldEvents.BLOCK_BROKEN && BlastBlockDrops.skipExtraEffect((ServerWorld)(Object)this, pos)) ci.cancel();
    }
}
