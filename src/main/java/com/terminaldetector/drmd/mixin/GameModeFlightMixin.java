package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.flight.FlightSystem;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.GameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hand movement back to vanilla on a committed mode change, before the next travel step. */
@Mixin(ServerPlayerEntity.class)
public abstract class GameModeFlightMixin {
    // A new entity after death or disconnect must not inherit the previous pilot's controls.
    @Unique private boolean drmd$resumeAfterSpectator;

    @Inject(method = "changeGameMode", at = @At("RETURN"))
    private void drmd$changePilotMode(GameMode requested, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ()) return;
        var player = (ServerPlayerEntity) (Object) this;
        var data = DescentPlayerData.get(player);
        if (player.isSpectator()) {
            drmd$resumeAfterSpectator = data.isEnabled() && FlightSystem.hasFreeControls(player, data);
            if (data.isEnabled()) FlightSystem.forceDisable(player, data);
        } else if (drmd$resumeAfterSpectator) {
            drmd$resumeAfterSpectator = false;
            if (!data.isEnabled() && FlightSystem.hasFreeControls(player, data)) {
                FlightSystem.enableWithoutMount(player, data);
                if (data.isEnabled()) player.fallDistance = 0;
            }
        }
    }
}
