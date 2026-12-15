package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.DescentCamera;
import com.terminaldetector.drmd.client.flight.BridgeView;
import com.terminaldetector.drmd.client.gravity.FootGravityCamera;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
 @Inject(method="renderHand",at=@At("HEAD"),cancellable=true)
 private void handStart(CallbackInfo ci){
     if(BridgeView.watching()){ci.cancel();return;}
     com.terminaldetector.drmd.client.render.HandRenderFrame.active=true;
 }
 @Inject(method="renderHand",at=@At("RETURN"))private void handEnd(CallbackInfo ci){com.terminaldetector.drmd.client.render.HandRenderFrame.active=false;}

	@Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
	private void drmd$cancelBob(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        if(BridgeView.watching()){ci.cancel();return;}
        if(!DescentCamera.ownsView())return;
		// View bob walks the camera along world axes, which fights any tilted frame.
        var player=net.minecraft.client.MinecraftClient.getInstance().player;
		if (DescentClientState.enabled || !FootGravityCamera.settled() || player!=null&&com.terminaldetector.drmd.world.contraption.boarding.BoardingPose.active(player)) ci.cancel();
	}

	/**
	 * 6DoF bank while flying; otherwise stabilize camera to local gravity UP
	 * (torch / wall / ceiling) so the world reads upright.
	 */
	@Inject(method = "tiltViewWhenHurt", at = @At("HEAD"), cancellable = true)
	private void drmd$cameraBank(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        if(BridgeView.watching()){ci.cancel();return;}
        if(!DescentCamera.ownsView())return;
		if (DescentClientState.enabled) {
            if(com.terminaldetector.drmd.client.render.HandRenderFrame.active){ci.cancel();return;}
			float roll = DescentCamera.viewRoll();
			if (Math.abs(roll) > 0.05f) {
				matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(roll));
			}
			// Fall-aftermath corkscrew — soft pitch toward planet to inspect meteor scars
			if (com.terminaldetector.drmd.client.config.DescentConfig.fallAftermath) {
				matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(18f));
				matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(
						(float) Math.sin((System.currentTimeMillis() % 8000L) / 8000.0 * Math.PI * 2) * 8f));
			}
			ci.cancel();
			return;
		}
        var player=net.minecraft.client.MinecraftClient.getInstance().player;
        if(player!=null&&com.terminaldetector.drmd.world.contraption.boarding.BoardingPose.active(player)){ci.cancel();return;}
		if (!FootGravityCamera.settled()) {
            // Bank belongs to the world camera. The held model is already in its lens frame,
            // just as in free flight, so applying the bank here makes the hands sweep again.
            if(com.terminaldetector.drmd.client.render.HandRenderFrame.active){ci.cancel();return;}
			FootGravityCamera.apply(matrices, tickDelta);
			ci.cancel();
		}
	}

	/** Mild FOV stretch under afterburner / speed — Descent menu FOV feel. */
	@Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
	private void drmd$fovBoost(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
        if(BridgeView.watching() || !DescentCamera.ownsView(camera))return;
		float boost = DescentCamera.fovBoost();
		if (boost > 0.01f) {
			cir.setReturnValue(cir.getReturnValueD() + boost);
		}
	}
}
