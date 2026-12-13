package com.terminaldetector.drmd.world.event;

import com.terminaldetector.drmd.world.event.TerrainImpactRecord.Kind;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TerrainImpactHistoryTest {
    private final UUID body = UUID.randomUUID();
    private final List<BlockPos> edits = List.of(new BlockPos(200, 523287, -500), new BlockPos(199, 523287, -500));

    @Test void sameSourceAndTickDoNotConflateDistinctCauses() {
        var state = new WorldEventState();
        assertEquals(0, state.latestImpactId());
        var strike = state.recordImpact(67, body, body, 42, edits, Kind.STATION);
        var debris = state.recordImpact(67, body, body, 42, edits, Kind.DEBRIS);
        assertNotEquals(strike.id(), debris.id());
        var restored = WorldEventState.fromNbt(state.writeNbt(new NbtCompound(), null), null);
        assertEquals(List.of(strike, debris), restored.recentImpacts());
        assertEquals(debris.id(), restored.latestImpactId());
        assertEquals(debris.id() + 1, restored.recordImpact(68, body, body, 43, edits, Kind.STATION).id());
    }

    @Test void olderAndUnrecognisedCausesRemainUnattributed() {
        var state = new WorldEventState();
        var legacy = state.recordImpact(67, body, body, 42, edits);
        assertEquals(Kind.UNKNOWN, legacy.kind());
        assertEquals(new TerrainImpactRecord(legacy.id(), 67, body, body, 42, edits), legacy);
        var tag = legacy.save();
        tag.remove("kind");
        tag.remove("construction");
        assertEquals(legacy, TerrainImpactRecord.load(tag));
        tag.putString("kind", "UNRECOGNISED");
        assertEquals(legacy, TerrainImpactRecord.load(tag));
    }

    @Test void rollingWindowKeepsNewestCausesAndDoesNotReuseEvictedIds() {
        var state = new WorldEventState();
        int limit = WorldEventState.IMPACT_HISTORY;
        for (int i = 1; i <= limit + 1; i++) state.recordImpact(i, body, body, i, edits, Kind.DEBRIS);
        assertEquals(2L, state.recentImpacts().getFirst().id());
        assertEquals(limit, state.recentImpacts().size());
        var saved = state.writeNbt(new NbtCompound(), null);
        var rows = saved.getList("terrainImpacts", NbtElement.COMPOUND_TYPE);
        rows.clear();
        var empty = WorldEventState.fromNbt(saved, null);
        assertEquals(0L, empty.latestImpactId());
        assertEquals(limit + 2L, empty.recordImpact(999, body, body, limit + 2, edits, Kind.STATION).id());
    }
}
