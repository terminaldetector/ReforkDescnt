package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.inventory.DroneLoadout;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.ClientConnection;
import net.minecraft.server.network.ServerPlayerEntity;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** Server thread only. Avoid serializing all slots on every steering sync. */
final class DroneLoadoutSync {
    private static final Map<ClientConnection, Snapshot> SENT = new WeakHashMap<>();

    private DroneLoadoutSync() {}

    // A respawn can replace the player on the same connection, and a dimension transfer
    // can replace the world without replacing either player or connection.
    static final class Session {
        private final WeakReference<Object> player, world;
        private final long sentAt;
        private final boolean menuOpen;

        Session(Object player, Object world, long tick, boolean menuOpen) {
            this.player = new WeakReference<>(player);
            this.world = new WeakReference<>(world);
            this.sentAt = tick;
            this.menuOpen = menuOpen;
        }

        boolean current(Object player, Object world, long tick, boolean menuOpen) {
            return this.player.get() == player && this.world.get() == world
                    && this.menuOpen == menuOpen && tick >= sentAt && tick - sentAt < 100;
        }
    }

    static final class Snapshot {
        private final Session session;
        private final ItemStack[] slots;
        private int cargoTier;
        private boolean parked;

        Snapshot(Session session, Inventory inventory, Snapshot previous) {
            this.session = session;
            // Counts and components may change in place after sending a packet.
            slots = new ItemStack[inventory.size()];
            for (int i = 0; i < slots.length; ++i) {
                var source = inventory.getStack(i);
                // An ammo count change should not re-copy every other mounted component.
                if (previous != null && i < previous.slots.length && ItemStack.areEqual(previous.slots[i], source)) {
                    slots[i] = previous.slots[i];
                    continue;
                }
                var copy = source.copy();
                // Stack copies share component values. Detach mutable custom tags from
                // third-party items so in-place edits also invalidate the snapshot.
                if (!copy.isEmpty()) {
                    var tag = copy.get(DataComponentTypes.CUSTOM_DATA);
                    if (tag != null) copy.set(DataComponentTypes.CUSTOM_DATA, detached(tag));
                }
                slots[i] = copy;
            }
        }

        static NbtComponent detached(NbtComponent tag) {
            // apply() copies before calling the editor. Avoid two full copies via of(copyNbt()).
            return tag.apply(ignored -> {});
        }

        boolean matches(Inventory inventory) {
            if (inventory.size() != slots.length) return false;
            for (int i = 0; i < slots.length; ++i) {
                if (!ItemStack.areEqual(slots[i], inventory.getStack(i))) return false;
            }
            return true;
        }
    }

    static void sync(ServerPlayerEntity player) {
        if (player.networkHandler == null) return;
        var connection = player.networkHandler.getConnection();
        if (!ServerPlayNetworking.canSend(player, ModNetworking.DroneLoadoutPayload.ID)) {
            SENT.remove(connection);
            return;
        }
        var world = player.getServerWorld();
        long tick = world.getTime();
        boolean menu = DroneLoadout.menuOpen(player);
        // The payload always represents the pilot's own slots, including when mounted.
        var data = DescentPlayerData.get(player);
        var inventory = data.droneLoadout();
        var last = SENT.get(connection);
        int cargoTier = com.terminaldetector.drmd.inventory.FlightCargo.tier(player);
        if (last != null && last.cargoTier == cargoTier && last.parked == data.isGliderParked()
                && last.session.current(player, world, tick, menu) && last.matches(inventory)) return;

        // An empty inventory is still a full, authoritative replacement on the wire.
        var current = new Snapshot(new Session(player, world, tick, menu), inventory, last);
        current.cargoTier = cargoTier;
        current.parked = data.isGliderParked();
        ServerPlayNetworking.send(player, new ModNetworking.DroneLoadoutPayload(DroneLoadout.save(player)));
        SENT.put(connection, current);
    }
}
