package com.terminaldetector.drmd.world.babel;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

/**
 * One relay per world. Like its PersistentState owner, accessed on the server thread.
 * Personal milestones are permanent. Opening the journal never records an observation.
 */
public final class BabelLedger {
    public static final int MAX_PLAYERS = 32_768;
    private static final int SCHEMA = 1;
    private static final byte OFFLINE = 0, ONLINE = 1, MISSING = 2;
    private static final int SEEN = 1, INFORMED = 2, REPAIRED = 4, CLAIMED = 8;
    private static final int REQUIRED = INFORMED | REPAIRED;

    private final Map<UUID, Integer> players = new HashMap<>();
    private byte relay = OFFLINE;
    private long revision;
    private NbtCompound quarantined;

    public long revision() { return revision; }
    public boolean available() { return quarantined == null && revision < Long.MAX_VALUE; }
    public boolean powered() { return relay == ONLINE; }
    public boolean missing() { return relay == MISSING; }

    private boolean has(UUID player, int bits) {
        return (players.getOrDefault(player, 0) & bits) == bits;
    }

    public boolean seen(UUID player) { return has(player, SEEN); }
    public boolean informed(UUID player) { return has(player, INFORMED); }
    public boolean repaired(UUID player) { return has(player, REPAIRED); }
    public boolean claimed(UUID player) { return has(player, CLAIMED); }

    // Never evict someone else's history to make room for a newcomer.
    private boolean writable(UUID player) {
        return available() && player != null && (players.size() < MAX_PLAYERS || players.containsKey(player));
    }

    private boolean record(UUID player, int bit) {
        if (!writable(player) || has(player, bit)) return false;
        players.put(player, players.getOrDefault(player, 0) | bit);
        revision++;
        return true;
    }

    public boolean observe(UUID player) { return record(player, SEEN); }
    public boolean inform(UUID player) { return record(player, INFORMED); }

    public boolean canRepair(UUID player) { return relay == OFFLINE && writable(player); }

    /** Power restoration and credit for its author are a single change, including repeat repairs. */
    public boolean repair(UUID player) {
        if (!canRepair(player)) return false;
        players.put(player, players.getOrDefault(player, 0) | REPAIRED);
        relay = ONLINE;
        revision++;
        return true;
    }

    public boolean canService(UUID player) { return powered() && writable(player) && !repaired(player); }

    /** A later visitor can fit a spare jumper without taking the shared lift offline. */
    public boolean service(UUID player) { return canService(player) && record(player, REPAIRED); }

    public boolean disable(boolean missing) {
        byte next = missing ? MISSING : OFFLINE;
        if (!available() || relay == next) return false;
        relay = next;
        revision++;
        return true;
    }

    public boolean claim(UUID player) {
        return powered() && has(player, REQUIRED) && record(player, CLAIMED);
    }

    public NbtCompound write() {
        if (quarantined != null) return quarantined.copy();
        var tag = new NbtCompound();
        tag.putInt("schema", SCHEMA);
        tag.putLong("revision", revision);
        tag.putByte("relay", relay);
        var rows = new NbtCompound();
        int claims = 0;
        for (var entry : players.entrySet()) {
            int flags = entry.getValue();
            rows.putByte(entry.getKey().toString(), (byte) flags);
            if ((flags & CLAIMED) != 0) claims++;
        }
        tag.put("players", rows);
        // Detect truncated history or a cleared claim marker before allowing another payout.
        tag.putInt("count", players.size());
        tag.putInt("claims", claims);
        return tag;
    }

    /** Replace, never merge. This also restores a pre-edit snapshot after a failed block update. */
    public void read(NbtCompound tag) {
        Objects.requireNonNull(tag);
        players.clear();
        quarantined = null;
        if (decode(tag)) return;
        // Never reinterpret unknown or partial save data as a fresh reward ledger.
        players.clear();
        relay = OFFLINE;
        revision = 0;
        quarantined = tag.copy();
    }

    private boolean decode(NbtCompound tag) {
        if (tag.getSize() != 6 || !tag.contains("schema", NbtElement.INT_TYPE) || tag.getInt("schema") != SCHEMA
                || !tag.contains("revision", NbtElement.LONG_TYPE) || !tag.contains("relay", NbtElement.BYTE_TYPE)
                || !tag.contains("players", NbtElement.COMPOUND_TYPE) || !tag.contains("count", NbtElement.INT_TYPE)
                || !tag.contains("claims", NbtElement.INT_TYPE)) return false;
        var rows = tag.getCompound("players");
        byte state = tag.getByte("relay");
        if (rows.getSize() > MAX_PLAYERS || rows.getSize() != tag.getInt("count")
                || state < OFFLINE || state > MISSING) return false;

        int claims = 0, milestones = 0;
        boolean restored = false;
        for (String key : rows.getKeys()) {
            if (key.length() != 36 || !rows.contains(key, NbtElement.BYTE_TYPE)) return false;
            UUID id;
            try { id = UUID.fromString(key); }
            catch (IllegalArgumentException invalid) { return false; }
            if (!id.toString().equals(key)) return false;
            int bits = rows.getByte(key);
            if (bits <= 0 || bits > (SEEN | INFORMED | REPAIRED | CLAIMED)) return false;
            if ((bits & CLAIMED) != 0) {
                if ((bits & REQUIRED) != REQUIRED) return false;
                claims++;
            }
            restored |= (bits & REPAIRED) != 0;
            milestones += Integer.bitCount(bits);
            players.put(id, bits);
        }
        if (claims != tag.getInt("claims") || (state == ONLINE && !restored)) return false;
        revision = tag.getLong("revision");
        relay = state;
        return revision >= milestones + (state == MISSING || (state == OFFLINE && restored) ? 1 : 0);
    }
}
