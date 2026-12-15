package com.terminaldetector.drmd.mixin.client;

import com.google.common.cache.CacheBuilder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.compat.CubicDhPayloads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.TimeUnit;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.multiplayer.fullData.FullDataPayloadReceiver",remap = false)
public abstract class CubicDhPayloadMixin {
    @WrapOperation(method="<init>",at=@At(value="INVOKE",
            target="Lcom/google/common/cache/CacheBuilder;expireAfterAccess(JLjava/util/concurrent/TimeUnit;)Lcom/google/common/cache/CacheBuilder;"),
            require=0,remap=false)
    private CacheBuilder<Object,Object> drmd$boundReceiver(CacheBuilder<Object,Object> builder,long age,TimeUnit unit,
            Operation<CacheBuilder<Object,Object>> original) {
        if (!CubicDhPayloads.supported() || age!=30 || unit!=TimeUnit.SECONDS)
            return original.call(builder,age,unit);
        return CubicDhPayloads.configure(builder,Boolean.getBoolean("drmd.cubicDhStats"));
    }
}
