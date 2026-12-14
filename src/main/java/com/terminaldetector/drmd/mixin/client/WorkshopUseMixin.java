package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.input.WorkshopPress;
import com.terminaldetector.drmd.world.enclave.EnclaveHeraldBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.world.GameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class WorkshopUseMixin {
    // Run after other handlers have had a chance to cancel the input, before sending the block packet.
    @Inject(method="doItemUse", at=@At(value="INVOKE", target="Lnet/minecraft/client/network/ClientPlayerInteractionManager;interactBlock(Lnet/minecraft/client/network/ClientPlayerEntity;Lnet/minecraft/util/Hand;Lnet/minecraft/util/hit/BlockHitResult;)Lnet/minecraft/util/ActionResult;"), cancellable=true)
    private void drmd$singleWorkshopUse(CallbackInfo ci) {
        var client = (MinecraftClient)(Object)this;
        var player = client.player;
        if (player == null || player.isSneaking() || client.world == null || client.interactionManager == null
                || client.interactionManager.getCurrentGameMode() != GameMode.SURVIVAL
                || !(client.crosshairTarget instanceof BlockHitResult hit)) return;

        var payment = player.getMainHandStack();
        var tool = player.getOffHandStack();
        boolean repair = payment.isOf(Items.IRON_INGOT) && tool.getCount() == 1 && tool.isDamaged() && tool.isDamageable();
        boolean supply = (payment.isOf(Items.RAW_IRON) || payment.isOf(Items.EMERALD)) && tool.isEmpty();
        if (!(repair || supply) || !(client.world.getBlockState(hit.getBlockPos()).getBlock() instanceof EnclaveHeraldBlock)) return;
        if (!((WorkshopPress.Binding)client.options.useKey).drmd$takeWorkshopPress()) ci.cancel();
    }
}
