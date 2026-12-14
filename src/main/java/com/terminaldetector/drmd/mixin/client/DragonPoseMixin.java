package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.PrimeArmour;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.EnderDragonEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Capture vanilla's actual animated pivots. Don't switch vertex buffers in the middle of the dragon pass. */
@Mixin(EnderDragonEntityRenderer.DragonEntityModel.class)
public abstract class DragonPoseMixin implements PrimeArmour.DragonPose {
    @Shadow @Final private ModelPart head;
    @Shadow @Final private ModelPart body;
    @Unique private MatrixStack.Entry drmd$headPose, drmd$bodyPose;
    @Override public MatrixStack.Entry drmd$visor() { return drmd$headPose; }
    @Override public MatrixStack.Entry drmd$harness() { return drmd$bodyPose; }

    @Inject(method="render", at=@At(value="INVOKE", ordinal=1,
            target="Lnet/minecraft/client/model/ModelPart;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V"))
    private void drmd$head(MatrixStack stack, VertexConsumer v, int light, int overlay, int colour, CallbackInfo ci) {
        stack.push();
        head.rotate(stack);
        drmd$headPose = stack.peek().copy();
        stack.pop();
    }

    @Inject(method="render", at=@At(value="INVOKE", ordinal=2,
            target="Lnet/minecraft/client/model/ModelPart;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V"))
    private void drmd$body(MatrixStack stack, VertexConsumer v, int light, int overlay, int colour, CallbackInfo ci) {
        stack.push();
        body.rotate(stack);
        drmd$bodyPose = stack.peek().copy();
        stack.pop();
    }
}
