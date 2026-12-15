package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.flight.UfoControlClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public class MouseMixin {
	@Shadow private double cursorDeltaX;
	@Shadow private double cursorDeltaY;
	@Unique private boolean drmd$menuClick;

	@Inject(method = "onMouseButton", at = @At("HEAD"))
	private void drmd$beforeButton(CallbackInfo ci) {
		drmd$menuClick = MinecraftClient.getInstance().currentScreen != null;
	}

	// A GUI button can relock the cursor before Mouse.tick consumes the last menu motion.
	// Clear only that pending sample, before sensitivity, flight smoothing or helm input.
	@Inject(method = "onMouseButton", at = @At("RETURN"))
	private void drmd$afterButton(CallbackInfo ci) {
		if (!drmd$menuClick) return;
		drmd$menuClick = false;
		var client = MinecraftClient.getInstance();
		if (client.currentScreen == null && client.player != null
				&& (DescentClientState.enabled || UfoControlClient.active())) {
			cursorDeltaX = cursorDeltaY = 0;
		}
	}

    @Inject(method="onMouseScroll",at=@At("HEAD"),cancellable=true)
    private void drmd$cycleWeapon(long window,double dx,double dy,CallbackInfo ci){
        var client=MinecraftClient.getInstance();
        if(window==client.getWindow().getHandle()
                && com.terminaldetector.drmd.client.input.DroneCombatInput.scroll(client,dy))ci.cancel();
    }

    @Redirect(
			method = "updateMouse",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"
			)
	)
	private void drmd$descentLook(ClientPlayerEntity player, double cursorDeltaX, double cursorDeltaY, double frameSeconds) {
		boolean open = MinecraftClient.getInstance().currentScreen == null;
        boolean local=com.terminaldetector.drmd.client.flight.DescentCamera.ownsView();
        if (local && open && com.terminaldetector.drmd.client.flight.GuidedMissileClient.mouse(cursorDeltaX,cursorDeltaY)) return;
		if(local&&open&&UfoControlClient.active()&&!net.minecraft.client.util.InputUtil.isKeyPressed(MinecraftClient.getInstance().getWindow().getHandle(),org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT)){UfoControlClient.mouse(cursorDeltaX,cursorDeltaY);return;}
		if (local&&DescentClientState.enabled&&open) {
			ShipAttitudeClient.applyMouse(player, cursorDeltaX, cursorDeltaY, frameSeconds);
		} else if (local&&open&&!com.terminaldetector.drmd.client.gravity.FootGravityCamera.settled()) {
			// A gravity torch redefines which way is up; look has to turn in that frame or the pilot
			// loses most of their headings the moment the surface goes vertical.
			com.terminaldetector.drmd.client.gravity.FootLook.applyMouse(player, cursorDeltaX, cursorDeltaY);
		} else {
			player.changeLookDirection(cursorDeltaX, cursorDeltaY);
		}
	}
}
