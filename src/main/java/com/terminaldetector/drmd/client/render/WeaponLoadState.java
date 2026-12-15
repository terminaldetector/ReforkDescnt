package com.terminaldetector.drmd.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/** Cosmetic server-authoritative gravity load; never drives capture/launch physics. */
public final class WeaponLoadState {
    // Server refreshes every 16 ticks. A pilot may leave broadcast range before releasing.
    private static final int TIMEOUT = 64;
    private static final Map<Integer, Load> LOADS = new HashMap<>();
    private static long nextSweep;
    private WeaponLoadState() {}

    private record Load(WeakReference<PlayerEntity> owner, float value, int captured, int refreshed) {
        boolean valid(PlayerEntity player) {
            return player != null && owner.get() == player && player.isAlive()
                    && player.age >= refreshed && player.age - refreshed <= TIMEOUT;
        }
    }

    private static PlayerEntity player(int id) {
        var client = MinecraftClient.getInstance();
        return client.world != null && client.world.getEntityById(id) instanceof PlayerEntity p ? p : null;
    }

    public static void accept(int id, java.util.UUID owner, float load) {
        if (!Float.isFinite(load)) return;
        var pilot = player(id);
        // A delayed packet (including release) cannot update a recycled entity id.
        if (pilot == null || !pilot.getUuid().equals(owner)) return;
        if (load <= 0) {
            LOADS.remove(id);
            return;
        }
        long now = System.nanoTime();
        if (now >= nextSweep) {
            LOADS.entrySet().removeIf(e -> !e.getValue().valid(player(e.getKey())));
            nextSweep = now + 3_000_000_000L;
        }
        var old = LOADS.get(id);
        boolean held = old != null && old.valid(pilot);
        LOADS.put(id, new Load(held ? old.owner : new WeakReference<>(pilot),
                Math.min(1f, load), held ? old.captured : pilot.age, pilot.age));
    }

    static float capturePulse(int id, float delta) {
        var load = LOADS.get(id);
        var pilot = MinecraftClient.getInstance().player;
        if (load == null || !load.valid(pilot)) return 0;
        float elapsed = pilot.age - load.captured + delta;
        return elapsed < 0 ? 0 : Math.max(0, 1 - elapsed / 12);
    }

    public static float get(int id) {
        var load = LOADS.get(id);
        if (load == null) return 0;
        if (load.valid(player(id))) return load.value;
        LOADS.remove(id);
        return 0;
    }
}
