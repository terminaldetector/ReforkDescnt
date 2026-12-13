package com.terminaldetector.drmd.world.event;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** History of a committed terrain edit. Material and geometry remain in the world. */
public record TerrainImpactRecord(long id, long tick, UUID body, UUID construction, long bodyRevision,
                                  List<BlockPos> changed, Kind kind) {
    public static final int MAX_BLOCKS = 8;

    public enum Kind { UNKNOWN, STATION, DEBRIS }

    public TerrainImpactRecord(long id, long tick, UUID body, UUID construction, long bodyRevision, List<BlockPos> changed) {
        this(id, tick, body, construction, bodyRevision, changed, Kind.UNKNOWN);
    }

    public TerrainImpactRecord {
        if (kind == null || id < 1 || bodyRevision < 0 || changed.isEmpty() || changed.size() > MAX_BLOCKS)
            throw new IllegalArgumentException("Invalid impact record");
        changed = changed.stream().map(BlockPos::toImmutable).toList();
    }

    NbtCompound save() {
        var tag = new NbtCompound();
        tag.putLong("id", id);
        tag.putString("kind", kind.name());
        tag.putLong("tick", tick);
        tag.putUuid("body", body);
        tag.putUuid("construction", construction);
        tag.putLong("bodyRevision", bodyRevision);
        int[] coordinates = new int[changed.size() * 3];
        int i = 0;
        for (var pos : changed) {
            coordinates[i++] = pos.getX();
            coordinates[i++] = pos.getY();
            coordinates[i++] = pos.getZ();
        }
        tag.putIntArray("xyz", coordinates);
        return tag;
    }

    static TerrainImpactRecord load(NbtCompound tag) {
        var xyz = tag.getIntArray("xyz");
        if (xyz.length == 0 || xyz.length % 3 != 0 || xyz.length > 3 * MAX_BLOCKS || !tag.containsUuid("body"))
            throw new IllegalArgumentException("Invalid terrain impact coordinates or identity");
        var positions = new ArrayList<BlockPos>(xyz.length / 3);
        for (int i = 0; i < xyz.length; i += 3) positions.add(new BlockPos(xyz[i], xyz[i + 1], xyz[i + 2]));
        var body = tag.getUuid("body");
        var construction = tag.containsUuid("construction") ? tag.getUuid("construction") : body;
        // Old saves never recorded a cause. Matching body and construction IDs are not evidence.
        Kind kind = switch (tag.getString("kind")) {
            case "STATION" -> Kind.STATION;
            case "DEBRIS" -> Kind.DEBRIS;
            default -> Kind.UNKNOWN;
        };
        return new TerrainImpactRecord(tag.getLong("id"), tag.getLong("tick"), body, construction,
                tag.getLong("bodyRevision"), positions, kind);
    }
}
