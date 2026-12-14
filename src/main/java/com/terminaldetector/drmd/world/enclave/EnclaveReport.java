package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.IntelSync;
import com.terminaldetector.drmd.world.orbit.StationSignal;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/** A player's dated account of one conversation, never a live sensor or mission receipt. */
record EnclaveReport(Topic topic, String clue, BlockPos target, BlockPos herald,
                     EnclaveOrigin origin, Role role, UUID speaker, long tick,
                     long eventId, long eventTick, boolean inspected, StationSignal station, long stationTick) {
    EnclaveReport(Topic topic, String clue, BlockPos target, BlockPos herald, EnclaveOrigin origin,
                  Role role, UUID speaker, long tick, long eventId, long eventTick, boolean inspected) {
        this(topic,clue,target,herald,origin,role,speaker,tick,eventId,eventTick,inspected,null,0);
    }

    boolean canBrief() {
        return topic == Topic.ORBITAL && inspected && "station".equals(clue);
    }

    EnclaveReport briefing(StationSignal signal, long now) {
        if (!canBrief() || station == signal) return this;
        return new EnclaveReport(topic,clue,target,herald,origin,role,speaker,tick,eventId,eventTick,true,signal,now);
    }

    String signalKey() {
        return station == null ? "" : station.name().toLowerCase(java.util.Locale.ROOT);
    }

    EnclaveReport(Topic topic, String clue, BlockPos target, BlockPos herald, EnclaveOrigin origin,
                  Role role, UUID speaker, long tick) {
        this(topic, clue, target, herald, origin, role, speaker, tick, 0, 0, false);
    }

    EnclaveReport complete() {
        return new EnclaveReport(topic,clue,target,herald,origin,role,speaker,tick,eventId,eventTick,true);
    }

    enum Topic { BABEL, EXPEDITION, ORBITAL, WORKSHOP }
    enum Role { HERALD, CARTOGRAPHER, SMITH, LIBRARIAN }

    EnclaveReport {
        if (role==Role.HERALD ? speaker!=null : speaker==null) throw new IllegalArgumentException("speaker");
        if (!clue.matches("[a-z_]{1,32}")) throw new IllegalArgumentException("clue");
        if (topic == Topic.ORBITAL ? eventId <= 0 : eventId != 0 || inspected)
            throw new IllegalArgumentException("Invalid contact event");
        target=target.toImmutable();
        herald=herald.toImmutable();
    }

    boolean sameSourceAndNews(EnclaveReport previous) {
        return previous!=null && previous.topic==topic && previous.eventId==eventId && previous.clue.equals(clue)
                && previous.target.equals(target) && previous.herald.equals(herald)
                && previous.origin==origin && previous.role==role
                && java.util.Objects.equals(previous.speaker,speaker);
    }

    private static IntelSync.Note display(EnclaveReport report) {
        return report == null ? null : new IntelSync.Note(report.clue, report.target, report.herald,
                report.origin.id, report.role.name().toLowerCase(java.util.Locale.ROOT), report.tick,
                report.eventId,report.eventTick,report.inspected,report.signalKey(),report.stationTick);
    }

    static IntelSync.View view(FactionMemory memory, UUID player) {
        return new IntelSync.View(display(memory.report(player, Topic.BABEL)),
                display(memory.report(player, Topic.EXPEDITION)),display(memory.report(player, Topic.ORBITAL)),
                display(memory.report(player, Topic.WORKSHOP)), memory.archive.notes(player));
    }

    NbtCompound write() {
        var tag=new NbtCompound();
        tag.putString("clue",clue);
        tag.putString("origin",origin.name());
        tag.putString("role",role.name());
        if (speaker!=null) tag.putUuid("speaker",speaker);
        tag.putIntArray("source",new int[]{herald.getX(),herald.getY(),herald.getZ()});
        tag.putIntArray("target",new int[]{target.getX(),target.getY(),target.getZ()});
        tag.putLong("tick",tick);
        if (topic == Topic.ORBITAL) {
            tag.putLong("eventId",eventId);
            tag.putLong("eventTick",eventTick);
            tag.putBoolean("inspected",inspected);
            if (station != null) {
                tag.putString("station",station.name());
                tag.putLong("stationTick",stationTick);
            }
        }
        return tag;
    }

    static EnclaveReport read(Topic topic,NbtCompound tag) {
        var report = new EnclaveReport(topic,tag.getString("clue"),point(tag,"target"),point(tag,"source"),
                EnclaveOrigin.valueOf(tag.getString("origin")),Role.valueOf(tag.getString("role")),
                tag.containsUuid("speaker") ? tag.getUuid("speaker") : null, tag.getLong("tick"),
                tag.getLong("eventId"),tag.getLong("eventTick"),tag.getBoolean("inspected"));
        if (!tag.contains("station")) return report;
        try {
            return report.briefing(StationSignal.valueOf(tag.getString("station")), tag.getLong("stationTick"));
        } catch (IllegalArgumentException futureSignal) {
            return report;
        }
    }

    private static BlockPos point(NbtCompound tag,String name) {
        var xyz=tag.getIntArray(name);
        if (xyz.length!=3) throw new IllegalArgumentException("point");
        return new BlockPos(xyz[0],xyz[1],xyz[2]);
    }
}
