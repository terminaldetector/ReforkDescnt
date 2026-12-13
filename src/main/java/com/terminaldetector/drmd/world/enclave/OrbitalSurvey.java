package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.IntelSync;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.event.TerrainImpactRecord;
import com.terminaldetector.drmd.world.event.WorldEventState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Personal observations of committed Overworld edits. Never materializes terrain or replays an impact. */
final class OrbitalSurvey {
    private final Map<UUID, LinkedHashSet<Long>> visits = new HashMap<>();

    boolean observed(UUID owner, long id) {
        var seen = visits.get(owner);
        return seen != null && seen.contains(id);
    }

    boolean observe(UUID owner, long id) {
        var seen = visits.computeIfAbsent(owner, key -> new LinkedHashSet<>());
        if (!seen.add(id)) return false;
        if (seen.size() > WorldEventState.IMPACT_HISTORY) seen.removeFirst();
        return true;
    }

    /** Keep the current lead until it is resolved. Local sources can't report remote impacts. */
    static TerrainImpactRecord lead(List<TerrainImpactRecord> history, EnclaveReport previous, BlockPos herald,
                                    boolean survey) {
        if (previous != null && !previous.inspected()) return null;
        double range = EnclaveSite.CELL * (survey ? 2.0 : 1.0);
        for (int i = history.size() - 1; i >= 0; i--) {
            var hit = history.get(i);
            if (previous != null && hit.id() <= previous.eventId()) break;
            if (herald.getSquaredDistance(hit.changed().getFirst()) <= range * range) return hit;
        }
        return null;
    }

    static boolean near(Vec3d feet, BlockPos target) {
        double x = feet.x - (target.getX() + .5);
        double y = feet.y - target.getY();
        double z = feet.z - (target.getZ() + .5);
        return x*x + y*y + z*z <= 64;
    }

    private void visit(ServerPlayerEntity player, FactionMemory memory, long id, BlockPos pos) {
        if (!near(player.getPos(), pos) || observed(player.getUuid(), id)) return;
        if (WorldAccess.of(player.getServerWorld()).readIfLoaded(pos).isEmpty()) return;
        if (observe(player.getUuid(),id)) memory.markDirty();
    }

    void check(ServerPlayerEntity player, FactionMemory memory, List<TerrainImpactRecord> history) {
        var owner = player.getUuid();
        var active = memory.report(owner, EnclaveReport.Topic.ORBITAL);
        // A delivered lead remains valid even after the world history has rolled over.
        if (active != null && !active.inspected()) {
            visit(player, memory, active.eventId(), active.target());
            if (complete(player, memory)) IntelSync.send(player,EnclaveReport.view(memory,owner));
        }
        for (var hit : history) {
            if (active == null || hit.id() > active.eventId())
                visit(player,memory,hit.id(),hit.changed().getFirst());
        }
    }

    static boolean complete(ServerPlayerEntity player, FactionMemory memory) {
        if (!memory.completeSurvey(player.getUuid())) return false;
        var note = memory.report(player.getUuid(), EnclaveReport.Topic.ORBITAL);
        player.sendMessage(Text.translatable("dialogue.drmd.contact.survey_done",note.eventId(),
                Text.translatable("dialogue.drmd.contact.origin."+note.origin().id),
                memory.getRep(player.getUuid(),note.origin())),false);
        if (note.canBrief()) player.sendMessage(Text.translatable("dialogue.drmd.contact.dock_return"),false);
        return true;
    }

    void write(NbtCompound root) {
        if (visits.isEmpty()) { root.remove("impactVisits"); return; }
        var saved = new NbtCompound();
        visits.forEach((player,ids) -> saved.putLongArray(player.toString(),ids.stream().mapToLong(Long::longValue).toArray()));
        root.put("impactVisits",saved);
    }

    void read(NbtCompound root) {
        var saved = root.getCompound("impactVisits");
        for (var key : saved.getKeys()) {
            try {
                var owner = UUID.fromString(key);
                var ids = saved.getLongArray(key);
                for (int i=Math.max(0,ids.length-WorldEventState.IMPACT_HISTORY);i<ids.length;i++)
                    if (ids[i]>0) observe(owner,ids[i]);
            } catch (IllegalArgumentException ignored) { /* Skip invalid player ids independently. */ }
        }
    }
}
