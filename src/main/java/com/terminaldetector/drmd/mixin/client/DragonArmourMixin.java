package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.PrimeArmour;
import com.terminaldetector.drmd.client.render.DragonBeamRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EnderDragonEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnderDragonEntityRenderer.class)
public abstract class DragonArmourMixin {
    @Shadow @Final private EnderDragonEntityRenderer.DragonEntityModel model;

    @Inject(method="render(Lnet/minecraft/entity/boss/dragon/EnderDragonEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at=@At("TAIL"))
    private void drmd$armour(EnderDragonEntity dragon, float yaw, float delta, MatrixStack stack,
                              VertexConsumerProvider buffers, int light, CallbackInfo ci) {
        if (!dragon.isInvisible() && dragon.ticksSinceDeath == 0 && (Object)model instanceof PrimeArmour.DragonPose pose) {
            PrimeArmour.dragon(pose, buffers, light);
            DragonBeamRenderer.draw(dragon, delta, pose.drmd$visor(), stack.peek(), buffers);
        }
    }
}
