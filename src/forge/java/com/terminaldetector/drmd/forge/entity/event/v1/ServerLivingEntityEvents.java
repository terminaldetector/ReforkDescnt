package com.terminaldetector.drmd.forge.entity.event.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import java.util.function.BiConsumer;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;

public final class ServerLivingEntityEvents {
    private ServerLivingEntityEvents() {}
    public static final Hook<BiConsumer<LivingEntity, DamageSource>> AFTER_DEATH = new Hook<>();
}
