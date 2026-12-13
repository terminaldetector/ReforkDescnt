package com.terminaldetector.drmd;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.world.ServerWorld;

/** Test-only passive observations at the exact native transition, even for a projectile gone by tick end. */
public final class FixtureEvents {
    private FixtureEvents() {}
    @FunctionalInterface interface Attempt { void record(LivingEntity target, DamageSource source, float amount); }
    @FunctionalInterface interface Hit { void record(LivingEntity target, DamageSource source, float initial, float amount, boolean blocked); }
    private static final CopyOnWriteArrayList<BiConsumer<Entity, ServerWorld>> TRACKING = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Attempt> ATTEMPTS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Hit> HITS = new CopyOnWriteArrayList<>();

    public static void observeTracking(BiConsumer<Entity, ServerWorld> listener) { TRACKING.add(listener); }
    static void observeAttempt(Attempt listener) { ATTEMPTS.add(listener); }
    static void observeDamage(Hit listener) { HITS.add(listener); }

    public static void tracking(Entity entity) {
        if (entity.getWorld() instanceof ServerWorld world) TRACKING.forEach(f -> f.accept(entity, world));
    }

    public static void attempt(LivingEntity target, DamageSource source, float amount) {
        ATTEMPTS.forEach(f -> f.record(target, source, amount));
    }

    public static void damage(LivingEntity target, DamageSource source, float initial, float amount, boolean blocked) {
        if (!target.isDead()) HITS.forEach(f -> f.record(target, source, initial, amount, blocked));
    }
}
