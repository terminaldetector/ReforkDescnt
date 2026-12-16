package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;

import com.terminaldetector.drmd.client.sky.LevelSky;
import com.terminaldetector.drmd.client.sky.LunarCelestialRenderer;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Overworld sky colour also supplies the native horizon fog colour. */
@Mixin(ClientWorld.class)
public class ClientWorldMixin {
    @Inject(method = "getSkyBrightness(F)F", at = @At("RETURN"), cancellable = true)
    private void drmd$lunarSky(float tickDelta, CallbackInfoReturnable<Float> cir) {
        float vanilla = cir.getReturnValueF();
        float light = LunarCelestialRenderer.skyBrightness((ClientWorld)(Object)this, vanilla);
        if (light != vanilla) cir.setReturnValue(light);
    }

    @Inject(method = "updateListeners", at = @At("TAIL"))
    private void drmd$refreshExitTerrain(net.minecraft.util.math.BlockPos pos, net.minecraft.block.BlockState previous,
            net.minecraft.block.BlockState state, int flags, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.terminaldetector.drmd.client.portal.PortalShaderBridge.blockChanged(pos);
        com.terminaldetector.drmd.client.light.BlockLights.changed((ClientWorld)(Object)this,pos,previous,state);
    }

	// require = 0 on purpose, and only here. The flight hooks are load-bearing — if one of those ever
	// stops matching, a crash is the right outcome, because silently skipping it reproduces exactly
	// the bug where the ship would not move. This one only tints a colour, so if a future mapping
	// moves the target it should degrade to a vanilla sky rather than take the game down with it.
	@Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true, require = 0)
	private void drmd$levelSky(Vec3d cameraPos, float tickDelta, CallbackInfoReturnable<Vec3d> cir) {
		ClientWorld self = (ClientWorld) (Object) this;
		if (!SkyContinuum.active(self) && (!com.terminaldetector.drmd.client.config.DescentConfig.hybridRender
				|| !com.terminaldetector.drmd.client.config.DescentConfig.levelSky)) return;
		if (self.getRegistryKey() != World.OVERWORLD
				|| com.terminaldetector.drmd.world.level.WorldModeAuthority.isVanilla(self)) return;
		Vec3d vanilla = cir.getReturnValue();
		if (vanilla == null || OptiFineBridge.mode().ownsSky()) return;
		Vec3d tinted = SkyContinuum.active(self)
				? SkyContinuum.tint(self, vanilla, cameraPos)
				: LevelSky.tint(vanilla, cameraPos.y);
		if (tinted != vanilla) cir.setReturnValue(tinted);
	}
}
