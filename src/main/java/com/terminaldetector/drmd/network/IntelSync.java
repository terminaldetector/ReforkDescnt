package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Read-only accounts collected in the Overworld. Never transmits a resident's UUID or live location. */
public final class IntelSync {
    private IntelSync() {}

    public record Note(String clue, BlockPos target, BlockPos herald, String origin, String role, long tick) {
        public Note {
            target = target.toImmutable();
            herald = herald.toImmutable();
            if (!key(clue) || !key(origin) || !key(role)) throw new IllegalArgumentException("Invalid contact key");
        }

        private static boolean key(String s) {
            return s.matches("[a-z_]{1,32}");
        }
    }

    public record View(Note babel, Note expedition) {
        boolean contains(Note n) { return n != null && (n.equals(babel) || n.equals(expedition)); }
    }

    private static final Identifier OVERWORLD = Identifier.of("minecraft", "overworld");
    private static final View EMPTY = new View(null, null);
    private static View notes = EMPTY;
    private static Note marked;
    private static boolean atSource;

    // Never pack BlockPos into a long. Stock height and the extended vertical range differ.
    private static void writePos(RegistryByteBuf b, BlockPos p) {
        b.writeInt(p.getX()).writeInt(p.getY()).writeInt(p.getZ());
    }

    private static BlockPos readPos(RegistryByteBuf b) {
        return new BlockPos(b.readInt(), b.readInt(), b.readInt());
    }

    private static void writeNote(RegistryByteBuf b, Note n) {
        b.writeBoolean(n != null);
        if (n == null) return;
        b.writeString(n.clue, 32);
        writePos(b, n.target);
        writePos(b, n.herald);
        b.writeString(n.origin, 32);
        b.writeString(n.role, 32);
        b.writeLong(n.tick);
    }

    private static Note readNote(RegistryByteBuf b) {
        if (!b.readBoolean()) return null;
        return new Note(b.readString(32), readPos(b), readPos(b), b.readString(32), b.readString(32), b.readLong());
    }

    public record Snapshot(View view) implements CustomPayload {
        public static final Id<Snapshot> ID = new Id<>(Identifier.of("drmd", "enclave_notes"));
        public static final PacketCodec<RegistryByteBuf, Snapshot> CODEC = PacketCodec.of((s, b) -> {
            writeNote(b, s.view.babel);
            writeNote(b, s.view.expedition);
        }, b -> new Snapshot(new View(readNote(b), readNote(b))));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(Snapshot.ID, Snapshot.CODEC);
    }

    public static void send(ServerPlayerEntity player, View view) {
        if (ServerPlayNetworking.canSend(player, Snapshot.ID)) ServerPlayNetworking.send(player, new Snapshot(view));
    }

    public static void receive(Snapshot snapshot) {
        notes = snapshot == null ? EMPTY : snapshot.view;
        // A fresh account never moves a manually selected waypoint to a different location.
        if (!notes.contains(marked)) marked = null;
    }

    public static View current(Identifier world) {
        return OVERWORLD.equals(world) ? notes : EMPTY;
    }

    public record Pin(BlockPos pos, boolean source) {}

    public static boolean selected(Identifier world, Note note, boolean source) {
        return source == atSource && current(world).contains(note) && note.equals(marked);
    }

    public static void pin(Identifier world, Note note, boolean source) {
        if (!current(world).contains(note)) return;
        marked = selected(world, note, source) ? null : note;
        atSource = source;
    }

    public static Pin pin(Identifier world) {
        if (!current(world).contains(marked)) return null;
        return new Pin(atSource ? marked.herald : marked.target, atSource);
    }
}
