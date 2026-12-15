package com.terminaldetector.drmd.forge.networking.v1;

import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

public final class PlayerLookup {
    private PlayerLookup() {}

    // Portal transfer must distinguish tracked bodies from untracked occupants who need a spawn
    // packet first. Store actual Forge pairings, keyed by connection to survive player respawns.
    private static final Map<Entity, Set<ServerPlayNetworkHandler>> TRACKERS = new IdentityHashMap<>();

    public static void install() {
        var bus = MinecraftForge.EVENT_BUS;
        bus.addListener((PlayerEvent.StartTracking event) -> {
            var target = event.getTarget();
            if (event.getEntity() instanceof ServerPlayerEntity player && player.networkHandler != null
                    // Vanilla mobs also receive a pose discontinuity after a portal crossing.
                    && (target instanceof net.minecraft.entity.mob.MobEntity
                    || "drmd".equals(Registries.ENTITY_TYPE.getId(target.getType()).getNamespace())))
                TRACKERS.computeIfAbsent(target, key -> new LinkedHashSet<>()).add(player.networkHandler);
        });
        bus.addListener((PlayerEvent.StopTracking event) -> {
            if (event.getEntity() instanceof ServerPlayerEntity player) {
                var observers = TRACKERS.get(event.getTarget());
                if (observers != null && observers.remove(player.networkHandler) && observers.isEmpty())
                    TRACKERS.remove(event.getTarget());
            }
        });
        bus.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getLevel() instanceof ServerWorld) TRACKERS.remove(event.getEntity());
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayerEntity player)
                TRACKERS.values().removeIf(observers -> observers.remove(player.networkHandler) && observers.isEmpty());
        });
        bus.addListener((ServerStoppedEvent event) -> TRACKERS.clear());
    }

    public static List<ServerPlayerEntity> tracking(Entity entity) {
        var observers = TRACKERS.get(entity);
        if (observers == null) return List.of();
        return observers.stream().map(handler -> handler.player).toList();
    }

    public static List<ServerPlayerEntity> around(ServerWorld world, Vec3d point, double radius) {
        double rangeSquared = radius * radius;
        return world.getPlayers(player -> player.squaredDistanceTo(point) <= rangeSquared);
    }
}
