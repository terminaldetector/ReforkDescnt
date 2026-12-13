package com.terminaldetector.drmd.world.threat;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

import java.util.EnumMap;
import java.util.EnumSet;

/** One power feed and one depot per geological district, scoped to the world's patrol save.
 * Missing cubes never count as broken power cells. Unknown records cannot mint more supplies. */
final class DistrictLedger {
    enum Power { UNKNOWN, ONLINE, OFFLINE }

    private final EnumMap<Zone,Power> feeds = new EnumMap<>(Zone.class);
    private final EnumSet<Zone> claimed = EnumSet.noneOf(Zone.class);
    private NbtElement opaque;

    Power power(Zone zone) { return feeds.getOrDefault(zone, Power.UNKNOWN); }

    boolean observe(Zone zone, Power value) {
        if (opaque != null || value == Power.UNKNOWN || value == power(zone)) return false;
        feeds.put(zone, value);
        return true;
    }

    boolean claim(Zone zone) {
        return opaque == null && claimed.add(zone);
    }

    static DistrictLedger read(NbtElement saved) {
        var ledger = new DistrictLedger();
        if (saved == null) return ledger;
        if (saved instanceof NbtCompound root && root.contains("schema",NbtElement.INT_TYPE)
                && root.getInt("schema") == 1) {
            try {
                for (String key : root.getKeys()) {
                    if (key.equals("schema")) continue;
                    Zone zone = Zone.valueOf(key);
                    if (!root.contains(key,NbtElement.BYTE_TYPE)) throw new IllegalArgumentException();
                    int flags = root.getByte(key);
                    if (flags < 0 || flags > 6 || (flags & 3) == 3) throw new IllegalArgumentException();
                    if ((flags & 1) != 0) ledger.feeds.put(zone,Power.ONLINE);
                    if ((flags & 2) != 0) ledger.feeds.put(zone,Power.OFFLINE);
                    if ((flags & 4) != 0) ledger.claimed.add(zone);
                }
                return ledger;
            } catch (IllegalArgumentException ignored) {
                ledger = new DistrictLedger();
            }
        }
        ledger.opaque = saved.copy();
        return ledger;
    }

    NbtElement write() {
        if (opaque != null) return opaque.copy();
        if (feeds.isEmpty() && claimed.isEmpty()) return null;
        var root = new NbtCompound();
        root.putInt("schema",1);
        for (var zone : Zone.values()) {
            int flags = switch (power(zone)) { case UNKNOWN -> 0; case ONLINE -> 1; case OFFLINE -> 2; };
            if (claimed.contains(zone)) flags |= 4;
            if (flags != 0) root.putByte(zone.name(),(byte)flags);
        }
        return root;
    }
}
