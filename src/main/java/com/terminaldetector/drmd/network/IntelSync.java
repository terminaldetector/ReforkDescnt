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

    public record Note(String clue, BlockPos target, BlockPos herald, String origin, String role, long tick,
                       long eventId, long eventTick, boolean inspected, String station, long stationTick) {
        public Note(String clue, BlockPos target, BlockPos herald, String origin, String role, long tick,
                    long eventId, long eventTick, boolean inspected) {
            this(clue,target,herald,origin,role,tick,eventId,eventTick,inspected,"",0);
        }
        public Note(String clue, BlockPos target, BlockPos herald, String origin, String role, long tick) {
            this(clue,target,herald,origin,role,tick,0,0,false);
        }

        public Note {
            target = target.toImmutable();
            herald = herald.toImmutable();
            if (!station.isEmpty() && (!inspected || !clue.equals("station") || eventId <= 0
                    || !station.matches("active|offline|captured|destroyed|unknown")))
                throw new IllegalArgumentException("Unexpected station report");
            if (!key(clue) || !key(origin) || !key(role)) throw new IllegalArgumentException("Invalid contact key");
        }

        private static boolean key(String s) {
            return s.matches("[a-z_]{1,32}");
        }
    }

    public record View(Note babel, Note expedition, Note orbital, Note workshop, java.util.List<Note> archive) {
        public View(Note babel,Note expedition,Note orbital,Note workshop) {
            this(babel,expedition,orbital,workshop,java.util.List.of());
        }
        public View(Note babel, Note expedition) { this(babel, expedition, null, null); }
        public View(Note babel, Note expedition, Note orbital) { this(babel, expedition, orbital, null); }
        public View {
            archive=java.util.List.copyOf(archive);
            if(archive.size()>4)throw new IllegalArgumentException("Archive count");
            if (orbital != null && orbital.eventId <= 0) throw new IllegalArgumentException("Invalid event ID");
        }
        boolean contains(Note n) { return n != null && (n.equals(babel) || n.equals(expedition) || n.equals(orbital) || n.equals(workshop) || archive.contains(n)); }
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

    private static void writeNote(RegistryByteBuf b, Note n, boolean orbital) {
        b.writeBoolean(n != null);
        if (n == null) return;
        b.writeString(n.clue, 32);
        writePos(b, n.target);
        writePos(b, n.herald);
        b.writeString(n.origin, 32);
        b.writeString(n.role, 32);
        b.writeLong(n.tick);
        if (orbital) {
            b.writeVarLong(n.eventId);
            b.writeLong(n.eventTick);
            b.writeBoolean(n.inspected);
            b.writeString(n.station, 16);
            if (!n.station.isEmpty()) b.writeLong(n.stationTick);
        }
    }

    private static Note readNote(RegistryByteBuf b, boolean orbital) {
        if (!b.readBoolean()) return null;
        var note = new Note(b.readString(32), readPos(b), readPos(b), b.readString(32), b.readString(32), b.readLong(),
                orbital ? b.readVarLong() : 0, orbital ? b.readLong() : 0, orbital && b.readBoolean());
        if (!orbital) return note;
        String signal = b.readString(16);
        return signal.isEmpty() ? note : new Note(note.clue, note.target, note.herald, note.origin, note.role,
                note.tick, note.eventId, note.eventTick, note.inspected, signal, b.readLong());
    }

    public record Snapshot(View view) implements CustomPayload {
        public static final Id<Snapshot> ID = new Id<>(Identifier.of("drmd", "enclave_notes_v4"));
        public static final PacketCodec<RegistryByteBuf, Snapshot> CODEC = PacketCodec.of((s, b) -> {
            writeNote(b, s.view.babel, false);
            writeNote(b, s.view.expedition, false);
            writeNote(b, s.view.orbital, true);
            writeNote(b, s.view.workshop, false);
            b.writeVarInt(s.view.archive.size());
            for(var n:s.view.archive)writeNote(b,n,false);
        }, b -> {
            var babel=readNote(b,false);
            var expedition=readNote(b,false);
            var orbital=readNote(b,true);
            var workshop=readNote(b,false);
            int size=b.readVarInt();
            if(size<0||size>4)throw new IllegalArgumentException("Archive count");
            var archive=new java.util.ArrayList<Note>(size);
            for(int i=0;i<size;i++)archive.add(readNote(b,false));
            return new Snapshot(new View(babel,expedition,orbital,workshop,archive));
        });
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
        if (marked != null && notes.orbital != null && marked.eventId == notes.orbital.eventId
                && marked.herald.equals(notes.orbital.herald) && marked.target.equals(notes.orbital.target)) {
            marked = notes.orbital;
        } else if (!notes.contains(marked)) marked = null;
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
