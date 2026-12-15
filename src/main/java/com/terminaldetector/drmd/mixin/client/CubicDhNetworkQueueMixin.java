package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.world.compat.CubicDhPayloads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.concurrent.Executor;

/** Only the completion of a received remote LOD request. World generation,
 * disk access, rendering, request limits and retries remain under DH. */
@Pseudo
@Mixin(targets="com.seibel.distanthorizons.core.multiplayer.client.AbstractFullDataNetworkRequestQueue",remap=false)
public abstract class CubicDhNetworkQueueMixin {
    @ModifyArg(method="sendNextRequest",at=@At(value="INVOKE",
            target="Ljava/util/concurrent/CompletableFuture;handleAsync(Ljava/util/function/BiFunction;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"),
            index=1, require=0, remap=false)
    private Executor drmd$decodeRemoteLod(Executor executor) {
        return CubicDhPayloads.executor(executor);
    }
}
