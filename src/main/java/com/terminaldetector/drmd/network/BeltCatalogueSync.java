package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitRecord;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltContact;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltStationFrame;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltStrike;
import com.terminaldetector.drmd.world.orbit.OrbitalBeltSector;
import com.terminaldetector.drmd.world.orbit.StationTrace;
import com.terminaldetector.drmd.world.orbit.StationSignal;
import com.terminaldetector.drmd.forge.entity.event.v1.ServerEntityWorldChangeEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayConnectionEvents;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.util.math.Vec3d;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import com.terminaldetector.drmd.world.level.LunarDebrisBelt;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.UUID;

/** The shared orbit evaluator needs only membership, identities and the cycle offsets of surviving tracks. */
public final class BeltCatalogueSync {
    private static final int CAPACITY = java.util.Arrays.stream(OrbitalBeltSector.values()).mapToInt(s -> s.maxMember() + 1).sum();
    private record Sent(Snapshot catalogue, StationPose station, long strikeAt) {}
    private static final Map<ServerPlayerEntity, Sent> SENT = new WeakHashMap<>();

    private static final Map<ServerPlayerEntity, LunarDebris> LUNAR_SENT = new WeakHashMap<>();

    // Physical receipts are shared by all observers in a world. No world or
    // entity references escape a sample, and no query requests a new ticket.
    private static final Map<ServerWorld, LunarObserver> OBSERVERS = new WeakHashMap<>();

    private static final class LunarObserver {
        private final UUID[] ids = new UUID[LunarDebrisBelt.COUNT];
        private long captured;
        private LunarDebris last;

        LunarDebris sample(ServerWorld world, UUID event, long epoch, int edge, long transferred) {
            long now = world.getTime();
            if (last == null || !event.equals(last.eventId())) {
                for (int i = 0; i < ids.length; i++) ids[i] = LunarDebrisBelt.id(event, i);
            } else if (captured == now && transferred == last.handedOff()) {
                return last;
            }
            var tracked = new ArrayList<LunarPoint>();
            for (long bits = transferred; bits != 0; bits &= bits - 1) {
                int index = Long.numberOfTrailingZeros(bits);
                var body = BodySpatialIndex.find(world, ids[index]).orElse(null);
                if (body == null || body.cells().isEmpty()) continue;
                var velocity = body.boardingMotionPaused() ? Vec3d.ZERO : body.physicsVelocity();
                tracked.add(new LunarPoint(index, velocity.lengthSquared() == 0 ? 0 : now,
                        body.physicsCentre(), velocity, (float)body.radius()));
            }
            captured = now;
            last = new LunarDebris(world.getRegistryKey().getValue(), event, epoch, edge, transferred, tracked);
            return last;
        }
    }

    public record LunarPoint(int index, long tick, Vec3d centre, Vec3d velocity, float radius) {
        public LunarPoint {
            if (index < 0 || index >= LunarDebrisBelt.COUNT || tick < 0 || !Float.isFinite(radius) || radius <= 0
                    || !Double.isFinite(centre.lengthSquared()) || !Double.isFinite(velocity.lengthSquared()))
                throw new IllegalArgumentException("Invalid physical lunar sample");
        }
        public Vec3d at(double time) {
            if (tick == 0) return centre;
            return centre.add(velocity.multiply(Math.clamp(time-tick, 0, 10) / 20));
        }
    }

    private BeltCatalogueSync() {}

    /** One immutable orbit recipe per failure. A bit is permanently set once the
     * matching fragment has handed ownership to the physical entity system. */
    public record LunarDebris(Identifier world, UUID eventId, long epochTick, int moonEdge, long handedOff, List<LunarPoint> tracked)
            implements CustomPayload {
        public LunarDebris(Identifier world, UUID eventId, long epochTick, int moonEdge, long handedOff) {
            this(world, eventId, epochTick, moonEdge, handedOff, List.of());
        }
        public LunarDebris {
            tracked = List.copyOf(tracked);
            long remaining = handedOff;
            for (var point : tracked) {
                long bit = 1L << point.index();
                if ((remaining & bit) == 0) throw new IllegalArgumentException("Duplicate or untransferred lunar sample");
                remaining &= ~bit;
            }
            if (world == null || eventId == null || epochTick < 0 ||
                    moonEdge < 1 || moonEdge > 1_000_000)
                throw new IllegalArgumentException("Invalid lunar debris epoch");
        }
        public static final Id<LunarDebris> ID = new Id<>(Identifier.of("drmd", "lunar_debris_v1"));
        public static final PacketCodec<RegistryByteBuf,LunarDebris> CODEC = PacketCodec.of((packet, buf) -> {
            buf.writeIdentifier(packet.world);
            buf.writeUuid(packet.eventId);
            buf.writeVarLong(packet.epochTick);
            buf.writeVarInt(packet.moonEdge);
            buf.writeLong(packet.handedOff);
            buf.writeByte(packet.tracked.size());
            for (var point : packet.tracked) {
                buf.writeByte(point.index);
                buf.writeVarLong(point.tick);
                buf.writeVec3d(point.centre);
                buf.writeVec3d(point.velocity);
                buf.writeFloat(point.radius);
            }
        }, buf -> {
            var world = buf.readIdentifier();
            var event = buf.readUuid();
            long epoch = buf.readVarLong();
            int edge = buf.readVarInt();
            long mask = buf.readLong();
            int count = buf.readUnsignedByte();
            if (count > Long.bitCount(mask)) throw new IllegalArgumentException("Excess lunar samples");
            var points = new ArrayList<LunarPoint>(count);
            for (int i = 0; i < count; i++) points.add(new LunarPoint(buf.readUnsignedByte(),
                    buf.readVarLong(),buf.readVec3d(),buf.readVec3d(),buf.readFloat()));
            return new LunarDebris(world, event, epoch, edge, mask, points);
        });
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public static void sendLunar(ServerPlayerEntity player, UUID eventId, long epochTick,
                                 int moonEdge, long handedOff) {
        if (!ServerPlayNetworking.canSend(player, LunarDebris.ID)) return;
        var world = player.getServerWorld();
        var packet = OBSERVERS.computeIfAbsent(world, ignored -> new LunarObserver())
                .sample(world, eventId, epochTick, moonEdge, handedOff);
        if (packet.equals(LUNAR_SENT.get(player))) return;
        ServerPlayNetworking.send(player, packet);
        LUNAR_SENT.put(player, packet);
    }

    private static void forget(ServerPlayerEntity player) {
        SENT.remove(player);
        LUNAR_SENT.remove(player);
    }

    public record Snapshot(Identifier world, List<BeltContact> contacts) implements CustomPayload {
        public Snapshot {
            if (contacts.size() > CAPACITY) throw new IllegalArgumentException("Invalid orbital catalogue size");
            contacts = List.copyOf(contacts);
        }

        public static final Id<Snapshot> ID = new Id<>(Identifier.of("drmd", "orbital_belt_v1"));
        public static final PacketCodec<RegistryByteBuf, Snapshot> CODEC = PacketCodec.of((payload, buf) -> {
            buf.writeIdentifier(payload.world);
            buf.writeVarInt(payload.contacts.size());
            for (var contact : payload.contacts) {
                buf.writeUuid(contact.id());
                buf.writeEnumConstant(contact.sector());
                buf.writeVarInt(contact.member());
                buf.writeVarInt(contact.cycleOffset());
            }
        }, buf -> {
            var dimension = buf.readIdentifier();
            int count = buf.readVarInt();
            if (count < 0 || count > CAPACITY) throw new IllegalArgumentException("Invalid orbital catalogue size");
            var contacts = new ArrayList<BeltContact>(count);
            for (int i = 0; i < count; i++) {
                var id = buf.readUuid();
                var sector = buf.readEnumConstant(OrbitalBeltSector.class);
                int member = buf.readVarInt(), offset = buf.readVarInt();
                if (member < 0 || member > sector.maxMember() || offset < 0 || offset >= OrbitalBeltSector.CYCLE_TICKS) {
                    throw new IllegalArgumentException("Invalid orbital track");
                }
                contacts.add(new BeltContact(id, sector, member, offset));
            }
            return new Snapshot(dimension, contacts);
        });

        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Motion of the physical reference section is independent of changes to catalogue membership. */
    public record StationPose(Identifier world, Optional<BeltStationFrame> frame,
                              List<StationTrace> physical,int unpowered,StationSignal signal) implements CustomPayload {
        public StationPose(Identifier world,Optional<BeltStationFrame> frame,List<StationTrace> physical,int mask) {
            this(world,frame,physical,mask,StationSignal.UNKNOWN);
        }
        public StationPose(Identifier world,Optional<BeltStationFrame> frame){this(world,frame,List.of(),0);}
        public StationPose {
            physical=List.copyOf(physical);
            if(physical.size()>StationTrace.LIMIT || (unpowered&~15)!=0)
                throw new IllegalArgumentException("Invalid station receipt");
            int mask=0;
            var known=new java.util.HashSet<java.util.UUID>();
            for(var part:physical){
                int bit=1<<(part.member()+1);
                if((mask&bit)!=0 || !known.add(part.id()))throw new IllegalArgumentException("Duplicate station receipt");
                mask|=bit;
            }
        }
        public static final Id<StationPose> ID = new Id<>(Identifier.of("drmd", "orbital_station_pose_v3"));
        public static final PacketCodec<RegistryByteBuf, StationPose> CODEC = PacketCodec.of((packet, buf) -> {
            buf.writeIdentifier(packet.world);
            buf.writeBoolean(packet.frame.isPresent());
            packet.frame.ifPresent(frame -> writeFrame(buf,frame));
            buf.writeByte(packet.unpowered);
            buf.writeEnumConstant(packet.signal);
            buf.writeByte(packet.physical.size());
            for(var part:packet.physical){
                buf.writeUuid(part.id());
                buf.writeByte(part.member());
                writeFrame(buf,part.frame());
                buf.writeInt(part.occupied());
            }
        }, buf -> {
            var dimension = buf.readIdentifier();
            Optional<BeltStationFrame> frame=buf.readBoolean()?Optional.of(readFrame(buf)):Optional.empty();
            int unpowered=buf.readUnsignedByte();
            var signal=buf.readEnumConstant(StationSignal.class);
            int count=buf.readUnsignedByte();
            if(count>StationTrace.LIMIT)throw new IllegalArgumentException("Excess station sections");
            var sections=new ArrayList<StationTrace>(count);
            for(int i=0;i<count;i++)sections.add(new StationTrace(buf.readUuid(),buf.readByte(),readFrame(buf),buf.readInt()));
            return new StationPose(dimension,frame,sections,unpowered,signal);
        });
        private static void writeFrame(RegistryByteBuf buf,BeltStationFrame frame){
            buf.writeVarLong(frame.worldTick());
            var pose = frame.pose();
            buf.writeVec3d(pose.centre());
            var q = pose.rotation();
            buf.writeDouble(q.x()); buf.writeDouble(q.y()); buf.writeDouble(q.z()); buf.writeDouble(q.w());
            buf.writeVec3d(pose.velocity());
            buf.writeVec3d(pose.angularVelocity());
        }
        private static BeltStationFrame readFrame(RegistryByteBuf buf){
            long tick=buf.readVarLong();
            var at=buf.readVec3d();
            var q=new Quat(buf.readDouble(),buf.readDouble(),buf.readDouble(),buf.readDouble());
            return new BeltStationFrame(tick,new AsteroidOrbitRecord.Pose(at,q,buf.readVec3d(),buf.readVec3d()));
        }
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** A short-lived visual receipt of a server-confirmed impact. Receipt never triggers world edits. */
    public record StationStrike(Identifier world, BeltStrike event) implements CustomPayload {
        public static final int LIGHT_TICKS = 20;
        public static final Id<StationStrike> ID = new Id<>(Identifier.of("drmd", "orbital_station_strike_v1"));
        public static final PacketCodec<RegistryByteBuf, StationStrike> CODEC = PacketCodec.of((packet, buf) -> {
            buf.writeIdentifier(packet.world());
            buf.writeVarLong(packet.event().cycle());
            buf.writeVarLong(packet.event().firedAt());
            buf.writeVec3d(packet.event().origin());
            buf.writeVec3d(packet.event().end());
        }, buf -> new StationStrike(buf.readIdentifier(), new BeltStrike(buf.readVarLong(), buf.readVarLong(), buf.readVec3d(), buf.readVec3d())));

        public float lightAt(double serverTick) {
            double age = serverTick - event.firedAt();
            return age < 0 || age >= LIGHT_TICKS ? 0f : (float) (1.0 - age / LIGHT_TICKS);
        }
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(Snapshot.ID, Snapshot.CODEC);
        PayloadTypeRegistry.playS2C().register(LunarDebris.ID, LunarDebris.CODEC);
        PayloadTypeRegistry.playS2C().register(StationPose.ID, StationPose.CODEC);
        PayloadTypeRegistry.playS2C().register(StationStrike.ID, StationStrike.CODEC);
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, before, after) -> forget(player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> forget(handler.player));
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (world.getTime() % 5 != 0 || world.getPlayers().isEmpty()) return;
            var payload = new Snapshot(world.getRegistryKey().getValue(), AsteroidOrbitSystem.distantBelt(world));
            var station = new StationPose(payload.world(), AsteroidOrbitSystem.distantStationFrame(world),
                    AsteroidOrbitSystem.physicalStation(world),AsteroidOrbitSystem.disconnectedWings(world),
                    AsteroidOrbitSystem.stationSignal(world));
            var strike = AsteroidOrbitSystem.distantStrike(world).map(hit -> new StationStrike(payload.world(), hit));
            long strikeAt = strike.map(event -> event.event().firedAt()).orElse(Long.MIN_VALUE);
            var state = new Sent(payload, station, strikeAt);
            for (var player : world.getPlayers()) {
                if (!ServerPlayNetworking.canSend(player, Snapshot.ID) || !ServerPlayNetworking.canSend(player, StationPose.ID)) continue;
                var previous = SENT.put(player, state);
                if (previous == null || !payload.equals(previous.catalogue())) ServerPlayNetworking.send(player, payload);
                if (previous == null || !station.equals(previous.station())) ServerPlayNetworking.send(player, station);
                if (strike.isPresent() && (previous == null || strikeAt != previous.strikeAt()) && ServerPlayNetworking.canSend(player, StationStrike.ID)) {
                    ServerPlayNetworking.send(player, strike.get());
                }
            }
        });
    }
}
