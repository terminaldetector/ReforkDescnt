package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.IntelSync;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/** A player's dated account of one conversation, never a live sensor or mission receipt. */
record EnclaveReport(Topic topic, String clue, BlockPos target, BlockPos herald,
                     EnclaveOrigin origin, Role role, UUID speaker, long tick) {
    enum Topic { BABEL, EXPEDITION }
    enum Role { HERALD, CARTOGRAPHER, SMITH, LIBRARIAN }

    EnclaveReport {
        if (role==Role.HERALD ? speaker!=null : speaker==null) throw new IllegalArgumentException("speaker");
        if (!clue.matches("[a-z_]{1,32}")) throw new IllegalArgumentException("clue");
        target=target.toImmutable();
        herald=herald.toImmutable();
    }

    boolean sameSourceAndNews(EnclaveReport previous) {
        return previous!=null && previous.topic==topic && previous.clue.equals(clue)
                && previous.target.equals(target) && previous.herald.equals(herald)
                && previous.origin==origin && previous.role==role
                && java.util.Objects.equals(previous.speaker,speaker);
    }

    private static IntelSync.Note display(EnclaveReport report) {
        return report == null ? null : new IntelSync.Note(report.clue, report.target, report.herald,
                report.origin.id, report.role.name().toLowerCase(java.util.Locale.ROOT), report.tick);
    }

    static IntelSync.View view(FactionMemory memory, UUID player) {
        return new IntelSync.View(display(memory.report(player, Topic.BABEL)),
                display(memory.report(player, Topic.EXPEDITION)));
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
        return tag;
    }

    static EnclaveReport read(Topic topic,NbtCompound tag) {
        return new EnclaveReport(topic,tag.getString("clue"),point(tag,"target"),point(tag,"source"),
                EnclaveOrigin.valueOf(tag.getString("origin")),Role.valueOf(tag.getString("role")),
                tag.containsUuid("speaker") ? tag.getUuid("speaker") : null, tag.getLong("tick"));
    }

    private static BlockPos point(NbtCompound tag,String name) {
        var xyz=tag.getIntArray(name);
        if (xyz.length!=3) throw new IllegalArgumentException("point");
        return new BlockPos(xyz[0],xyz[1],xyz[2]);
    }
}
