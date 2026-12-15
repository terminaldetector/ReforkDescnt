package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.energy.EnergyPreset;
import com.terminaldetector.drmd.energy.EnergySystem;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import java.util.List;

public final class ModNetworking {
    public record PortalProjectorPayload(int slot,boolean reset,float x,float y,float z) implements CustomPayload {
        public static final Id<PortalProjectorPayload> ID=new Id<>(Identifier.of(DescentMod.MOD_ID,"portal_projector"));
        public static final PacketCodec<RegistryByteBuf,PortalProjectorPayload> CODEC=PacketCodec.of((p,b)->{
            b.writeVarInt(p.slot);b.writeBoolean(p.reset);b.writeFloat(p.x);b.writeFloat(p.y);b.writeFloat(p.z);
        },b->new PortalProjectorPayload(b.readVarInt(),b.readBoolean(),b.readFloat(),b.readFloat(),b.readFloat()));
        @Override public Id<? extends CustomPayload> getId(){return ID;}
    }
	public static final Identifier INPUT_ID = Identifier.of(DescentMod.MOD_ID, "input_v2");
	public static final Identifier SYNC_ID = Identifier.of(DescentMod.MOD_ID, "sync");
	public static final Identifier ACTION_ID = Identifier.of(DescentMod.MOD_ID, "action");
	public static final Identifier PLANET_ID = Identifier.of(DescentMod.MOD_ID, "planet");
	public static final Identifier SURFACE_ID = Identifier.of(DescentMod.MOD_ID, "surface");

 public record DroneLoadoutPayload(net.minecraft.nbt.NbtCompound nbt) implements CustomPayload {
  public static final Id<DroneLoadoutPayload> ID=new Id<>(Identifier.of("drmd","drone_loadout"));
  public static final PacketCodec<RegistryByteBuf,DroneLoadoutPayload> CODEC=PacketCodec.of((p,b)->b.writeNbt(p.nbt),b->new DroneLoadoutPayload(b.readNbt()));
  public Id<? extends CustomPayload> getId(){return ID;}
 }
 public record DroneTriggerPayload(int mask) implements CustomPayload {
  public static final Id<DroneTriggerPayload> ID=new Id<>(Identifier.of("drmd","drone_trigger"));
  public static final PacketCodec<RegistryByteBuf,DroneTriggerPayload> CODEC=PacketCodec.of((p,b)->b.writeVarInt(p.mask),b->new DroneTriggerPayload(b.readVarInt()));
  public Id<? extends CustomPayload> getId(){return ID;}
 }
	public record InputPayload(int portalEpoch, float forward, float strafe, float vertical, float roll,
							   boolean dash, boolean hook, boolean afterburner,
							   boolean attitude, float fx, float fy, float fz,
							   float ux, float uy, float uz) implements CustomPayload {
		public static final Id<InputPayload> ID = new Id<>(INPUT_ID);
		public static final PacketCodec<RegistryByteBuf, InputPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeVarInt(payload.portalEpoch);
					buf.writeFloat(payload.forward);
					buf.writeFloat(payload.strafe);
					buf.writeFloat(payload.vertical);
					buf.writeFloat(payload.roll);
					buf.writeBoolean(payload.dash);
					buf.writeBoolean(payload.hook);
					buf.writeBoolean(payload.afterburner);
					buf.writeBoolean(payload.attitude);
					buf.writeFloat(payload.fx);
					buf.writeFloat(payload.fy);
					buf.writeFloat(payload.fz);
					buf.writeFloat(payload.ux);
					buf.writeFloat(payload.uy);
					buf.writeFloat(payload.uz);
				},
				buf -> new InputPayload(
						buf.readVarInt(),
						buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
						buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
						buf.readBoolean(),
						buf.readFloat(), buf.readFloat(), buf.readFloat(),
						buf.readFloat(), buf.readFloat(), buf.readFloat()
				)
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	public record SyncPayload(boolean enabled, float energy, float energyMax, float shield, float shieldMax,
							  float roll, float speed, int rocketSub, String preset, float gravy,
							  float dashCd, float gravityFactor, boolean alwaysRun, boolean flightAssist,
							  boolean radar, boolean footGravity, float localUx, float localUy, float localUz,
							  float velX, float velY, float velZ,
							  float accel, float drag, float maxSpeed, float allocEngines,
							  int afterburnerTier
	) implements CustomPayload {
		public static final Id<SyncPayload> ID = new Id<>(SYNC_ID);
		public static final PacketCodec<RegistryByteBuf, SyncPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeBoolean(payload.enabled);
					buf.writeFloat(payload.energy);
					buf.writeFloat(payload.energyMax);
					buf.writeFloat(payload.shield);
					buf.writeFloat(payload.shieldMax);
					buf.writeFloat(payload.roll);
					buf.writeFloat(payload.speed);
					buf.writeVarInt(payload.rocketSub);
					buf.writeString(payload.preset);
					buf.writeFloat(payload.gravy);
					buf.writeFloat(payload.dashCd);
					buf.writeFloat(payload.gravityFactor);
					buf.writeBoolean(payload.alwaysRun);
					buf.writeBoolean(payload.flightAssist);
					buf.writeBoolean(payload.radar);
					buf.writeBoolean(payload.footGravity);
					buf.writeFloat(payload.localUx);
					buf.writeFloat(payload.localUy);
					buf.writeFloat(payload.localUz);
					buf.writeFloat(payload.velX);
					buf.writeFloat(payload.velY);
					buf.writeFloat(payload.velZ);
					buf.writeFloat(payload.accel);
					buf.writeFloat(payload.drag);
					buf.writeFloat(payload.maxSpeed);
					buf.writeFloat(payload.allocEngines);
					buf.writeVarInt(payload.afterburnerTier);
				},
				buf -> new SyncPayload(
						buf.readBoolean(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readVarInt(),
						buf.readString(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readBoolean(),
						buf.readBoolean(),
						buf.readBoolean(),
						buf.readBoolean(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readFloat(),
						buf.readVarInt()
				)
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

    /** Request only a view. The server derives the hull and its camera list from the live control lease. */
    public record BridgeRequestPayload() implements CustomPayload {
        public static final Id<BridgeRequestPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "bridge_request"));
        public static final PacketCodec<RegistryByteBuf, BridgeRequestPayload> CODEC =
                PacketCodec.of((p,b) -> {}, b -> new BridgeRequestPayload());
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Local block coordinates for a hull, full-width world coordinates for a stationary lens. */
    public record CameraMount(int x, int y, int z, Direction facing) {
        public BlockPos pos() { return new BlockPos(x,y,z); }
        public Vec3d eye() { return Vec3d.ofCenter(pos()).add(Vec3d.of(facing.getVector()).multiply(.61)); }
    }

    public record BridgeViewPayload(Identifier dimension, int bodyId, int selected,
                                    List<CameraMount> cameras) implements CustomPayload {
        public static final int MAX_MOUNTS = 24;
        public BridgeViewPayload {
            if (bodyId < -1 || cameras.size() > MAX_MOUNTS || selected < -1 || selected >= cameras.size()
                    || (selected == -1 && bodyId == -1) || (selected >= 0 && cameras.size() != 1))
                throw new IllegalArgumentException("Invalid bridge camera selection");
            cameras = List.copyOf(cameras);
        }
        public static final Id<BridgeViewPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "bridge_view"));
        public static final PacketCodec<RegistryByteBuf, BridgeViewPayload> CODEC = PacketCodec.of((p,b) -> {
            b.writeIdentifier(p.dimension);
            b.writeInt(p.bodyId);
            b.writeByte(p.selected);
            b.writeByte(p.cameras.size());
            for (var camera : p.cameras) {
                b.writeInt(camera.x);
                b.writeInt(camera.y);
                b.writeInt(camera.z);
                b.writeEnumConstant(camera.facing);
            }
        }, b -> {
            var dimension = b.readIdentifier();
            int body = b.readInt(), selected = b.readByte(), count = b.readUnsignedByte();
            if (count > MAX_MOUNTS) throw new IllegalArgumentException("Too many bridge cameras");
            var cameras = new java.util.ArrayList<CameraMount>(count);
            for (int i=0; i<count; i++)
                cameras.add(new CameraMount(b.readInt(),b.readInt(),b.readInt(),b.readEnumConstant(Direction.class)));
            return new BridgeViewPayload(dimension,body,selected,cameras);
        });
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

	public record CoastStationPayload(BlockPos center) implements CustomPayload {
		public static final Id<CoastStationPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "coast_station"));
		public static final PacketCodec<RegistryByteBuf, CoastStationPayload> CODEC = PacketCodec.of(
				(p, b) -> {
					b.writeBoolean(p.center != null);
					if (p.center != null) {
						b.writeInt(p.center.getX());
						b.writeInt(p.center.getY());
						b.writeInt(p.center.getZ());
					}
				}, b -> new CoastStationPayload(b.readBoolean() ? new BlockPos(b.readInt(), b.readInt(), b.readInt()) : null));
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	public record ActionPayload(String action) implements CustomPayload {
		public static final Id<ActionPayload> ID = new Id<>(ACTION_ID);
		public static final PacketCodec<RegistryByteBuf, ActionPayload> CODEC = PacketCodec.tuple(
				PacketCodecs.STRING, ActionPayload::action, ActionPayload::new
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/**
	 * Server → client planet snapshot: the world seed, the cells a reactor burned, and the
	 * catalogue of built landmarks the horizon stands up as silhouettes.
	 *
	 * <p>The surface itself follows from the seed, so this goes out once on join and again only when
	 * one of the other two changes. Its predecessor streamed a viewport of six hundred cells —
	 * height, tint and flags each — on every player tick.
	 *
	 * <p>Only what a silhouette needs is sent: where a thing is, how big it is, its colour and its
	 * kind. The shape is rebuilt on the client from the kind, because a mast and a dish cost two
	 * boxes to describe and kilobytes to transmit.
	 */
	public record PlanetPayload(long seed, java.util.List<Long> scarCells,
								java.util.List<Landmark> landmarks, java.util.List<Long> pendingColumns) implements CustomPayload {
		public PlanetPayload(long seed, java.util.List<Long> scarCells, java.util.List<Landmark> landmarks) {
			this(seed, scarCells, landmarks, java.util.List.of());
		}

		// Preserve the Sol 33 packet layout. A scar cell is within ±937500 on either
		// axis, hence the high 12 bits of its packed key can only be 0 or 0xfff.
		// Older renderers ignore out-of-world keys. New ones recover both signed
		// block coordinates without mislabelling predicted impacts as burnt terrain.
		private static final long PENDING = 0x5a30000000000000L;
		private static final long COORD = (1L << 26) - 1;
		public static final int MAX_PENDING = 1024;
		private static long wireColumn(long point) {
			int x = (int) (point >> 32), z = (int) point;
			if (Math.abs((long) x) > 29_999_980 || Math.abs((long) z) > 29_999_980)
				throw new IllegalArgumentException("Impact beyond world boundary");
			return PENDING | ((x & COORD) << 26) | (z & COORD);
		}

		private static long readColumn(long wire) {
			long x = (wire << 12) >> 38;
			long z = (wire << 38) >> 38;
			return (x << 32) | (z & 0xffffffffL);
		}

		public record Landmark(int x, int y, int z, int sizeX, int sizeY, int sizeZ,
							   int colour, int kind) {}

		/** Cap so a heavily bombed world cannot turn one join into a megabyte. */
		public static final int MAX_SCARS = 2048;
		/** Cap on landmarks — well past what a horizon can distinguish. */
		public static final int MAX_LANDMARKS = 512;

		public static final Id<PlanetPayload> ID = new Id<>(PLANET_ID);
		public static final PacketCodec<RegistryByteBuf, PlanetPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeLong(payload.seed);
					int p = Math.min(payload.pendingColumns.size(), MAX_PENDING);
					int n = Math.min(payload.scarCells.size(), MAX_SCARS - p);
					buf.writeVarInt(n + p);
					for (int i = 0; i < p; i++) buf.writeLong(wireColumn(payload.pendingColumns.get(i)));
					for (int i = 0; i < n; i++) {
						buf.writeLong(payload.scarCells.get(i));
					}
					int m = Math.min(payload.landmarks.size(), MAX_LANDMARKS);
					buf.writeVarInt(m);
					for (int i = 0; i < m; i++) {
						Landmark l = payload.landmarks.get(i);
						buf.writeInt(l.x());
						buf.writeInt(l.y());
						buf.writeInt(l.z());
						buf.writeVarInt(l.sizeX());
						buf.writeVarInt(l.sizeY());
						buf.writeVarInt(l.sizeZ());
						buf.writeInt(l.colour());
						buf.writeVarInt(l.kind());
					}
				},
				buf -> {
					long seed = buf.readLong();
					int n = buf.readVarInt();
					if (n < 0 || n > MAX_SCARS) throw new IllegalArgumentException("Invalid planet cell count");
					java.util.ArrayList<Long> cells = new java.util.ArrayList<>(n);
					java.util.ArrayList<Long> pending = new java.util.ArrayList<>();
					for (int i = 0; i < n; i++) {
						long key = buf.readLong();
						if (key >>> 52 != PENDING >>> 52) cells.add(key);
						else if (pending.size() < MAX_PENDING) pending.add(readColumn(key));
					}
					int m = buf.readVarInt();
					if (m < 0 || m > MAX_LANDMARKS) throw new IllegalArgumentException("Invalid planet landmark count");
					java.util.ArrayList<Landmark> marks = new java.util.ArrayList<>(m);
					for (int i = 0; i < m; i++) {
						marks.add(new Landmark(
								buf.readInt(), buf.readInt(), buf.readInt(),
								buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
								buf.readInt(), buf.readVarInt()));
					}
					return new PlanetPayload(seed, cells, marks, pending);
				}
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/**
	 * Server → client: one observed surface section.
	 *
	 * <p>Sent a few at a time, only for the area a pilot's horizon would want, and only once — the
	 * client keeps what it has been given. Terrain that nobody has changed never needs sending
	 * again, so this converges to nothing rather than repeating itself.
	 */
	public record SurfacePayload(long key, byte[] data) implements CustomPayload {
		public static final Id<SurfacePayload> ID = new Id<>(SURFACE_ID);
		public static final PacketCodec<RegistryByteBuf, SurfacePayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeLong(payload.key);
					buf.writeVarInt(payload.data.length);
					buf.writeBytes(payload.data);
				},
				buf -> {
					long key = buf.readLong();
					int n = buf.readVarInt();
					// A section is a fixed size; anything else is a build mismatch, not a section.
					if (n < 0 || n > 1 << 20) {
						buf.skipBytes(buf.readableBytes());
						return new SurfacePayload(key, new byte[0]);
					}
					byte[] data = new byte[n];
					buf.readBytes(data);
					return new SurfacePayload(key, data);
				}
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	public record ReliefPayload(EarthRelief relief) implements CustomPayload {
		public static final Id<ReliefPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "earth_relief"));
		public static final PacketCodec<RegistryByteBuf, ReliefPayload> CODEC = PacketCodec.of(
				(p, buf) -> buf.writeBytes(p.relief.encode()), buf -> {
					boolean flat = buf.getUnsignedShort(buf.readerIndex()) == EarthRelief.FLAT_TAG;
					byte[] data = new byte[flat ? EarthRelief.FLAT_BYTES : EarthRelief.BYTES];
					buf.readBytes(data);
					return new ReliefPayload(EarthRelief.decode(data));
				});
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	public static final Identifier SCAFFOLD_ID = Identifier.of(DescentMod.MOD_ID, "scaffold");
	public static final Identifier REACTOR_SYNC_ID = Identifier.of(DescentMod.MOD_ID, "reactor_sync");
	public static final Identifier FATE_ID = Identifier.of(DescentMod.MOD_ID, "fate");
	public static final Identifier UFO_MOTION_ID = Identifier.of(DescentMod.MOD_ID, "ufo_motion");

	/** Local visual smoke snapshot, with double precision for the cubic world. */
	public record SmokePayload(Identifier dimension, java.util.List<SmokeSystem.Sample> clouds) implements CustomPayload {
        // The original wire format uses 32 bits for RGB. Keep its three colour bytes intact.
        private static final int DECORATIVE = 1 << 24;

        private static SmokeSystem.Sample decode(RegistryByteBuf buf) {
            long id = buf.readVarLong();
            var position = new net.minecraft.util.math.Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            float radius = buf.readFloat(), density = buf.readFloat();
            int packed = buf.readInt();
            return new SmokeSystem.Sample(id, position, radius, density, packed & 0x00ff_ffff, (packed & DECORATIVE) == 0);
        }

		public static final Id<SmokePayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "smoke_v2"));
		public static final PacketCodec<RegistryByteBuf, SmokePayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeIdentifier(payload.dimension());
					buf.writeVarInt(payload.clouds().size());
					for (var cloud : payload.clouds()) {
						buf.writeVarLong(cloud.id());
						buf.writeDouble(cloud.position().x);
						buf.writeDouble(cloud.position().y);
						buf.writeDouble(cloud.position().z);
						buf.writeFloat(cloud.radius());
						buf.writeFloat(cloud.density());
						buf.writeInt((cloud.color() & 0x00ff_ffff) | (cloud.conceals() ? 0 : DECORATIVE));
					}
				},
				buf -> {
					var dimension = buf.readIdentifier();
					int count = buf.readVarInt();
					if (count < 0 || count > com.terminaldetector.drmd.world.smoke.SmokeSystem.MAX_VISIBLE) {
						throw new io.netty.handler.codec.DecoderException("Invalid smoke cloud count: " + count);
					}
					var clouds = new java.util.ArrayList<SmokeSystem.Sample>(count);
					for (int i = 0; i < count; i++) {
						clouds.add(decode(buf));
					}
					return new SmokePayload(dimension, clouds);
				});
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/** Server → client reactor breaches, meteor falls, last detonation stamp. */
	public record ReactorSyncPayload(
			java.util.List<Breach> breaches,
			java.util.List<Fall> falls,
			int lastX, int lastY, int lastZ,
			long lastGameTime,
			boolean lastOrbital
	) implements CustomPayload {
		public record Breach(int x, int y, int z, String phase, int ticksLeft, boolean orbital, String vitality) {}
		public record Fall(int x, int z, int ticksLeft, int intensity) {}

		public static final Id<ReactorSyncPayload> ID = new Id<>(REACTOR_SYNC_ID);
		public static final PacketCodec<RegistryByteBuf, ReactorSyncPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeVarInt(payload.breaches.size());
					for (Breach b : payload.breaches) {
						buf.writeInt(b.x);
						buf.writeInt(b.y);
						buf.writeInt(b.z);
						buf.writeString(b.phase == null ? "" : b.phase);
						buf.writeVarInt(b.ticksLeft);
						buf.writeBoolean(b.orbital);
						buf.writeString(b.vitality == null ? "" : b.vitality);
					}
					buf.writeVarInt(payload.falls.size());
					for (Fall f : payload.falls) {
						buf.writeInt(f.x);
						buf.writeInt(f.z);
						buf.writeVarInt(f.ticksLeft);
						buf.writeVarInt(f.intensity);
					}
					buf.writeInt(payload.lastX);
					buf.writeInt(payload.lastY);
					buf.writeInt(payload.lastZ);
					buf.writeLong(payload.lastGameTime);
					buf.writeBoolean(payload.lastOrbital);
				},
				buf -> {
					int bn = buf.readVarInt();
					java.util.ArrayList<Breach> breaches = new java.util.ArrayList<>(bn);
					for (int i = 0; i < bn; i++) {
						breaches.add(new Breach(
								buf.readInt(), buf.readInt(), buf.readInt(),
								buf.readString(), buf.readVarInt(), buf.readBoolean(), buf.readString()));
					}
					int fn = buf.readVarInt();
					java.util.ArrayList<Fall> falls = new java.util.ArrayList<>(fn);
					for (int i = 0; i < fn; i++) {
						falls.add(new Fall(buf.readInt(), buf.readInt(), buf.readVarInt(), buf.readVarInt()));
					}
					return new ReactorSyncPayload(
							breaches, falls,
							buf.readInt(), buf.readInt(), buf.readInt(),
							buf.readLong(), buf.readBoolean());
				}
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/** Server → client world fate (silence / void endings). */
	public record FatePayload(String fate, int decayTicks) implements CustomPayload {
		public static final Id<FatePayload> ID = new Id<>(FATE_ID);
		public static final PacketCodec<RegistryByteBuf, FatePayload> CODEC = PacketCodec.tuple(
				PacketCodecs.STRING, FatePayload::fate,
				PacketCodecs.VAR_INT, FatePayload::decayTicks,
				FatePayload::new
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/**
	 * Server → client Sky UFO continuous motion snapshot — two of these bracket every point the
	 * client renders between them ({@code StructureMotion.interpolate}), so the hull can be drawn as
	 * a smoothly-interpolated visual batch instead of moved block by block. Velocity is carried
	 * alongside position even though the base interpolation only needs two positional keyframes: it's
	 * the hook for dead-reckoning a late or dropped packet, not consumed by anything yet.
	 */
	public record UfoMotionPayload(int entityId, double x, double y, double z, float yaw,
									float velX, float velY, float velZ, long tick) implements CustomPayload {
		public static final Id<UfoMotionPayload> ID = new Id<>(UFO_MOTION_ID);
		public static final PacketCodec<RegistryByteBuf, UfoMotionPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeVarInt(payload.entityId);
					buf.writeDouble(payload.x);
					buf.writeDouble(payload.y);
					buf.writeDouble(payload.z);
					buf.writeFloat(payload.yaw);
					buf.writeFloat(payload.velX);
					buf.writeFloat(payload.velY);
					buf.writeFloat(payload.velZ);
					buf.writeLong(payload.tick);
				},
				buf -> new UfoMotionPayload(
						buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
						buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readLong())
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

    /** Optional mode metadata; the published scaffold frame schema remains unchanged. */
    public record ConstructionModePayload(boolean active) implements CustomPayload {
        public static final Id<ConstructionModePayload> ID=new Id<>(Identifier.of(DescentMod.MOD_ID,"construction_mode"));
        public static final PacketCodec<RegistryByteBuf,ConstructionModePayload> CODEC=PacketCodec.of(
            (payload,buf)->buf.writeBoolean(payload.active),buf->new ConstructionModePayload(buf.readBoolean()));
        @Override public Id<? extends CustomPayload> getId(){return ID;}
    }

	/** Server → client construction scaffold frame (locked positions). */
	public record ScaffoldPayload(boolean active, String shapeId, java.util.List<net.minecraft.util.math.BlockPos> positions)
			implements CustomPayload {
		public static final Id<ScaffoldPayload> ID = new Id<>(SCAFFOLD_ID);
		public static final PacketCodec<RegistryByteBuf, ScaffoldPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeBoolean(payload.active);
					buf.writeString(payload.shapeId == null ? "" : payload.shapeId);
					buf.writeVarInt(payload.positions.size());
					for (net.minecraft.util.math.BlockPos p : payload.positions) {
						buf.writeBlockPos(p);
					}
				},
				buf -> {
					boolean active = buf.readBoolean();
					String shape = buf.readString();
					int n = buf.readVarInt();
                    if(n<0 || n>384)throw new IllegalArgumentException("Invalid scaffold cell count");
					java.util.ArrayList<net.minecraft.util.math.BlockPos> list = new java.util.ArrayList<>(n);
					for (int i = 0; i < n; i++) list.add(buf.readBlockPos());
					return new ScaffoldPayload(active, shape, list);
				}
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/** Client → server construction apply (empty modules list = clear override). */
	public record ConstructionPayload(String weaponId, net.minecraft.nbt.NbtList modules) implements CustomPayload {
		public static final Identifier CONSTRUCTION_ID = Identifier.of(DescentMod.MOD_ID, "construction");
		public static final Id<ConstructionPayload> ID = new Id<>(CONSTRUCTION_ID);
		public static final PacketCodec<RegistryByteBuf, ConstructionPayload> CODEC = PacketCodec.of(
				(payload, buf) -> {
					buf.writeString(payload.weaponId);
					net.minecraft.nbt.NbtCompound root=new net.minecraft.nbt.NbtCompound();
                    root.put("modules",payload.modules);
                    buf.writeNbt(root);
				},
				buf -> {
					String id = buf.readString();
					net.minecraft.nbt.NbtCompound root = buf.readNbt();
                    net.minecraft.nbt.NbtList list = root==null ? new net.minecraft.nbt.NbtList() :
                            root.getList("modules",net.minecraft.nbt.NbtElement.COMPOUND_TYPE);
					return new ConstructionPayload(id, list);
				}
		);
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	/** Atomic portal correction: basis and flight velocity must change together. */
	public record PortalFramePayload(int epoch, net.minecraft.util.math.Vec3d forward,
			net.minecraft.util.math.Vec3d up, net.minecraft.util.math.Vec3d velocity) implements CustomPayload {
		public static final Id<PortalFramePayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "portal_frame"));
		private static void writeVector(RegistryByteBuf buf, net.minecraft.util.math.Vec3d v) {
			buf.writeDouble(v.x); buf.writeDouble(v.y); buf.writeDouble(v.z);
		}
		private static net.minecraft.util.math.Vec3d readVector(RegistryByteBuf buf) {
			return new net.minecraft.util.math.Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
		}
		public static final PacketCodec<RegistryByteBuf, PortalFramePayload> CODEC = PacketCodec.of(
			(p, buf) -> { buf.writeVarInt(p.epoch); writeVector(buf, p.forward); writeVector(buf, p.up); writeVector(buf, p.velocity); },
			buf -> new PortalFramePayload(buf.readVarInt(), readVector(buf), readVector(buf), readVector(buf)));
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	private ModNetworking() {}

	/** Cosmetic events survive even when the projectile hits and is removed in its first tick. */
    public record WeaponLoadPayload(int ownerId, java.util.UUID owner, float load) implements CustomPayload {
        public static final Id<WeaponLoadPayload> ID=new Id<>(Identifier.of(DescentMod.MOD_ID,"weapon_load"));
        public static final PacketCodec<RegistryByteBuf,WeaponLoadPayload> CODEC=PacketCodec.of(
                (p,b)->{ b.writeVarInt(p.ownerId); b.writeUuid(p.owner); b.writeFloat(p.load); },
                b->new WeaponLoadPayload(b.readVarInt(),b.readUuid(),b.readFloat()));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
    public static void weaponLoad(ServerPlayerEntity player,float load) {
        var event=new WeaponLoadPayload(player.getId(),player.getUuid(),load);
        for(var watcher:com.terminaldetector.drmd.forge.networking.v1.PlayerLookup.around(player.getServerWorld(),player.getPos(),128))
            ServerPlayNetworking.send(watcher,event);
    }

    public record BlastChipPayload(double x, double y, double z, int state) implements CustomPayload {
        public static final Id<BlastChipPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "blast_chips"));
        public static final PacketCodec<RegistryByteBuf, BlastChipPayload> CODEC = PacketCodec.of(
                (p, buf) -> {
                    buf.writeDouble(p.x); buf.writeDouble(p.y); buf.writeDouble(p.z); buf.writeVarInt(p.state);
                }, buf -> new BlastChipPayload(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarInt()));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public static void blastChips(net.minecraft.server.world.ServerWorld world, net.minecraft.util.math.Vec3d origin,
                                  net.minecraft.block.BlockState source) {
        var event = new BlastChipPayload(origin.x, origin.y, origin.z, net.minecraft.block.Block.getRawIdFromState(source));
        for (var watcher : com.terminaldetector.drmd.forge.networking.v1.PlayerLookup.around(world, origin, 48))
            ServerPlayNetworking.send(watcher, event);
    }

    public record DragonBeamPayload(int dragon, double x, double y, double z, int elapsed) implements CustomPayload {
        public static final int LOCK = 20, FIRE = 30, END = 45;
        public static final Id<DragonBeamPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "dragon_beam"));
        public static final PacketCodec<RegistryByteBuf, DragonBeamPayload> CODEC = PacketCodec.of(
                (p, buf) -> {
                    buf.writeVarInt(p.dragon);
                    buf.writeDouble(p.x);
                    buf.writeDouble(p.y);
                    buf.writeDouble(p.z);
                    buf.writeByte(p.elapsed);
                }, buf -> new DragonBeamPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readByte()));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public static void dragonBeam(net.minecraft.entity.boss.dragon.EnderDragonEntity dragon,
                                  net.minecraft.util.math.Vec3d end, int elapsed) {
        var event = new DragonBeamPayload(dragon.getId(), end.x, end.y, end.z, elapsed);
        for (var watcher : com.terminaldetector.drmd.forge.networking.v1.PlayerLookup.around(
                (net.minecraft.server.world.ServerWorld)dragon.getWorld(), dragon.getPos(), 128))
            ServerPlayNetworking.send(watcher, event);
    }

	public record ShotFxPayload(double x, double y, double z, int rgb, float scale, boolean impact) implements CustomPayload {
		public static final Id<ShotFxPayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "shot_fx"));
		public static final PacketCodec<RegistryByteBuf, ShotFxPayload> CODEC = PacketCodec.of(
				(p, buf) -> { buf.writeDouble(p.x); buf.writeDouble(p.y); buf.writeDouble(p.z);
					buf.writeInt(p.rgb); buf.writeFloat(p.scale); buf.writeBoolean(p.impact); },
				buf -> new ShotFxPayload(buf.readDouble(), buf.readDouble(), buf.readDouble(),
						buf.readInt(), buf.readFloat(), buf.readBoolean()));
		@Override public Id<? extends CustomPayload> getId() { return ID; }
	}

	public static void shotFx(net.minecraft.server.world.ServerWorld world, net.minecraft.util.math.Vec3d pos,
			int rgb, float scale, boolean impact) {
		var event = new ShotFxPayload(pos.x, pos.y, pos.z, rgb, scale, impact);
		for (var player : com.terminaldetector.drmd.forge.networking.v1.PlayerLookup.around(world, pos, 128))
			ServerPlayNetworking.send(player, event);
	}

    public record PhysicsProfilePayload(String profile,boolean canChange) implements CustomPayload {
        public static final Id<PhysicsProfilePayload> ID=new Id<>(Identifier.of(DescentMod.MOD_ID,"physics_profile"));
        public static final PacketCodec<RegistryByteBuf,PhysicsProfilePayload> CODEC=PacketCodec.of(
            (p,buf)->{buf.writeString(p.profile);buf.writeBoolean(p.canChange);},
            buf->new PhysicsProfilePayload(buf.readString(),buf.readBoolean()));
        @Override public Id<? extends CustomPayload> getId(){return ID;}
    }

	public static void register() {
        com.terminaldetector.drmd.world.mega.UfoControlSystem.register();
        FlightBodyNetworking.register();
        TerrainImpactSync.register();
        BoardingNetworking.register();
        com.terminaldetector.drmd.world.portal.MobPortalPose.register();
        com.terminaldetector.drmd.world.portal.gun.PortalShotFx.register();
        PayloadTypeRegistry.playC2S().register(PortalProjectorPayload.ID,PortalProjectorPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(PortalProjectorPayload.ID,(p,c)->c.server().execute(()->
            com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem.trigger(c.player(),p.slot(),p.reset(),new net.minecraft.util.math.Vec3d(p.x(),p.y(),p.z()))));
        PayloadTypeRegistry.playS2C().register(PhysicsProfilePayload.ID,PhysicsProfilePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(DroneLoadoutPayload.ID,DroneLoadoutPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(WeaponLoadPayload.ID,WeaponLoadPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BlastChipPayload.ID, BlastChipPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(DragonBeamPayload.ID, DragonBeamPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ShotFxPayload.ID, ShotFxPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(PortalFramePayload.ID, PortalFramePayload.CODEC);
		PayloadTypeRegistry.playC2S().register(DroneTriggerPayload.ID,DroneTriggerPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(DroneTriggerPayload.ID,(payload,context)->context.server().execute(()->com.terminaldetector.drmd.inventory.DroneArsenal.receive(context.player(),payload.mask())));
        PayloadTypeRegistry.playC2S().register(InputPayload.ID, InputPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(ActionPayload.ID, ActionPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(ConstructionPayload.ID, ConstructionPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(SyncPayload.ID, SyncPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ConstructionPayload.ID, ConstructionPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ScaffoldPayload.ID, ScaffoldPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ConstructionModePayload.ID,ConstructionModePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(SmokePayload.ID, SmokePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ReactorSyncPayload.ID, ReactorSyncPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(FatePayload.ID, FatePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(PlanetPayload.ID, PlanetPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(CoastStationPayload.ID, CoastStationPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BridgeViewPayload.ID, BridgeViewPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BridgeRequestPayload.ID, BridgeRequestPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(BridgeRequestPayload.ID, (p,c) ->
                com.terminaldetector.drmd.world.mega.UfoControlSystem.requestBridge(c.player()));
		PayloadTypeRegistry.playS2C().register(ReliefPayload.ID, ReliefPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(SurfacePayload.ID, SurfacePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(UfoMotionPayload.ID, UfoMotionPayload.CODEC);

		ServerPlayNetworking.registerGlobalReceiver(InputPayload.ID, (payload, context) -> {
			ServerPlayerEntity player = context.player();
            if(!player.isAlive() || !DescentPlayerData.get(player).isEnabled()) {
                FlightSystem.clearInput(player.getUuid());
                return;
            }
            FlightSystem.InputState in = FlightSystem.input(player);
			in.receive(context.server().getTicks(), payload.forward(), payload.strafe(),
                    payload.vertical(), payload.roll(), payload.afterburner(), payload.dash());
			if (payload.hook()) FlightSystem.toggleHook(player);
			if (payload.attitude() && payload.portalEpoch() == DescentPlayerData.get(player).portalEpoch()) {
				DescentPlayerData data = DescentPlayerData.get(player);
				data.setShipAttitude(
						payload.fx(), payload.fy(), payload.fz(),
						payload.ux(), payload.uy(), payload.uz());
			}
		});

		ServerPlayNetworking.registerGlobalReceiver(ActionPayload.ID, (payload, context) -> {
			ServerPlayerEntity player = context.player();
			DescentPlayerData data = DescentPlayerData.get(player);
			switch (payload.action()) {
				case "physics_standard" -> com.terminaldetector.drmd.physics.PhysicsProfileState.request(player,com.terminaldetector.drmd.physics.PhysicsProfile.STANDARD);
                case "physics_expanded" -> com.terminaldetector.drmd.physics.PhysicsProfileState.request(player,com.terminaldetector.drmd.physics.PhysicsProfile.EXPANDED);
                case "toggle" -> {if(!com.terminaldetector.drmd.world.mega.UfoControlSystem.release(player))FlightSystem.toggle(player);}
				case "enable" -> FlightSystem.enable(player, data);
				case "dash" -> FlightSystem.tryDash(player);
				// Legacy toggle kept for /d6 alwaysrun; hold-R is the Descent path via InputPayload.
				case "alwaysrun" -> data.setAlwaysRun(!data.isAlwaysRun());
				case "flightassist" -> data.setFlightAssist(!data.isFlightAssist());
				case "radar" -> data.setRadarEnabled(!data.isRadarEnabled());
				case "sector_0", "sector_1", "sector_2", "sector_3", "sector_5", "sector_6" ->
                    com.terminaldetector.drmd.inventory.DroneArsenal.cycle(player, payload.action().charAt(7)-'0');
                case "flight_mine" -> com.terminaldetector.drmd.inventory.DroneArsenal.mine(player);
                case "rocket_next" -> data.setRocketSubmode(data.getRocketSubmode() + 1);
				case "reset_roll" -> {
					data.levelShipAttitude(player);
					data.setRoll(0);
					data.setRollVel(0);
				}
				// Creative helpers from the options screen. Gated here rather than on the client:
				// the sender decides nothing, the server does.
				case "creative_ship" -> {
					if (player.isCreative()) {
						player.giveItemStack(new net.minecraft.item.ItemStack(
								com.terminaldetector.drmd.weapon.items.ModItems.PYRO_GX));
					}
				}
				case "creative_kit" -> {
					if (player.isCreative()) {
						player.giveItemStack(new net.minecraft.item.ItemStack(
								com.terminaldetector.drmd.entity.ModWorldBlocks.GRAVITY_TORCH, 16));
						player.giveItemStack(new net.minecraft.item.ItemStack(
								com.terminaldetector.drmd.entity.ModWorldBlocks.DRILL_RIG, 4));
						player.giveItemStack(new net.minecraft.item.ItemStack(
								com.terminaldetector.drmd.weapon.items.ModItems.PYRO_GX));
						for (var w : com.terminaldetector.drmd.weapon.registry.ArsenalCatalog.creativeWeapons()) {
							player.giveItemStack(new net.minecraft.item.ItemStack(w));
						}
						for (var egg : com.terminaldetector.drmd.weapon.items.ModItems.creativeSpawnEggs()) {
							player.giveItemStack(new net.minecraft.item.ItemStack(egg));
						}
					}
				}
				case "preset_balanced" -> EnergySystem.setPreset(data, EnergyPreset.BALANCED);
				case "preset_assault" -> EnergySystem.setPreset(data, EnergyPreset.ASSAULT);
				case "preset_interceptor" -> EnergySystem.setPreset(data, EnergyPreset.INTERCEPTOR);
				case "preset_siege" -> EnergySystem.setPreset(data, EnergyPreset.SIEGE);
				case "drone_inventory" -> {
                    if(player.currentScreenHandler==player.playerScreenHandler){
                        com.terminaldetector.drmd.inventory.DroneLoadout.setMenuOpen(player,true);
                        if(player.isCreative())player.playerScreenHandler.syncState();
                    }
                }
                case "cargo_1", "cargo_2" -> com.terminaldetector.drmd.inventory.FlightCargo.open(player,
                        payload.action().equals("cargo_1") ? 0 : 1);
                case "drone_inventory_close" -> com.terminaldetector.drmd.inventory.DroneLoadout.setMenuOpen(player,false);
                case "guide0","guide1","guide2","guide3","guide4","guide5","guide6","guide7","guide8","guide9","guide10" -> {
                    if(player.currentScreenHandler==player.playerScreenHandler && player.currentScreenHandler.getCursorStack().isEmpty())
                        com.terminaldetector.drmd.entity.SupporterService.action(player,Integer.parseInt(payload.action().substring(5)));
                }
                case "equip_propulsion" -> equipPropulsion(player);
				case "unequip_propulsion" -> unequipPropulsion(player);
				case "equip_slot:UPPER" -> equipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.UPPER);
				case "equip_slot:LOWER" -> equipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.LOWER);
				case "equip_slot:SIDE_LEFT" -> equipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.SIDE_LEFT);
				case "equip_slot:SIDE_RIGHT" -> equipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.SIDE_RIGHT);
				case "unequip_slot:UPPER" -> unequipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.UPPER);
				case "unequip_slot:LOWER" -> unequipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.LOWER);
				case "unequip_slot:SIDE_LEFT" -> unequipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.SIDE_LEFT);
				case "unequip_slot:SIDE_RIGHT" -> unequipSlot(player, com.terminaldetector.drmd.entity.ShipWeaponSlot.SIDE_RIGHT);
				default -> {
					String a = payload.action();
					// Creative ship physics from ShipCustomizeScreen — server gates creative.
					if (player.isCreative() && a != null && a.contains(":")) {
						int colon = a.indexOf(':');
						String key = a.substring(0, colon);
						try {
							float val = Float.parseFloat(a.substring(colon + 1));
							PyroShipEntity ship = pilotedShip(player);
							switch (key) {
								case "accel" -> {
									float v = net.minecraft.util.math.MathHelper.clamp(val, 500f, 12000f);
									if (ship != null) ship.setAccel(v); else data.setAccel(v);
								}
								case "drag" -> {
									float v = net.minecraft.util.math.MathHelper.clamp(val, 0.1f, 8f);
									if (ship != null) ship.setDrag(v); else data.setDrag(v);
								}
								case "maxspeed" -> {
									float v = net.minecraft.util.math.MathHelper.clamp(val, 400f, 6000f);
									if (ship != null) ship.setMaxSpeed(v); else data.setMaxSpeed(v);
								}
								default -> {}
							}
						} catch (NumberFormatException ignored) {}
					}
				}
			}
			syncPlayer(player, data);
		});

		ServerPlayNetworking.registerGlobalReceiver(ConstructionPayload.ID, (payload, context) -> {
			ServerPlayerEntity player = context.player();
			if (!player.hasPermissionLevel(2) && !player.getServer().isSingleplayer()) {
				return; // only ops / SP can publish constructions
			}
			// Phase 5: Workshop's first-ever access gate. Before this, any player who reached the
			// screen (M keybind, no game-mode check) could publish a live construction override.
			// The screen still opens for anyone (see ShipCustomizeScreen/CreativeToolsScreen doc) —
			// only the write-back is restricted, and only to creative, matching every other
			// creative-tuning path in this class (the sender decides nothing, the server does).
			if (!player.isCreative()) {
				return;
			}
			String id = com.terminaldetector.drmd.workshop.ConstructionRegistry.normalize(payload.weaponId());
            if(!com.terminaldetector.drmd.workshop.ConstructionValidation.validId(id) ||
                    com.terminaldetector.drmd.weapon.registry.WeaponRegistry.get(id)==null) return;
            var accepted=com.terminaldetector.drmd.workshop.ClusterModule.listFromNbt(payload.modules());
            if(!com.terminaldetector.drmd.workshop.ConstructionValidation.valid(accepted)) return;
			if (payload.modules() == null || payload.modules().isEmpty()) {
				com.terminaldetector.drmd.workshop.ConstructionRegistry.clearOverride(id);
			} else {
				var mods = com.terminaldetector.drmd.workshop.ClusterModule.listFromNbt(payload.modules());
				com.terminaldetector.drmd.workshop.ConstructionRegistry.setOverride(id, mods);
			}
			// Broadcast to all players so clients update FP view + muzzles
			for (ServerPlayerEntity p : player.getServer().getPlayerManager().getPlayerList()) {
				ServerPlayNetworking.send(p, payload);
			}
		});
	}

	/** The Pyro GX this player is currently riding, or {@code null} — the ship-vs-pilot resolution
	 *  point shared by every action/sync path that touches accel/drag/maxSpeed/afterburnerTier. */
	private static PyroShipEntity pilotedShip(ServerPlayerEntity player) {
		return player.getVehicle() instanceof PyroShipEntity ship ? ship : null;
	}

	/** Socket the held accelerator module into the propulsion slot, returning whatever was already
	 *  there to hand. Retires the old free "ab_1".."ab_4" instant tier-switch — a tier now has to be
	 *  crafted and socketed, not clicked. */
	private static void equipPropulsion(ServerPlayerEntity player) {
		PyroShipEntity ship = pilotedShip(player);
		if (ship == null) return;
		net.minecraft.item.ItemStack held = player.getMainHandStack();
		if (held.isEmpty() || !(held.getItem() instanceof com.terminaldetector.drmd.flight.AcceleratorModuleItem)) {
			player.sendMessage(net.minecraft.text.Text.literal("§7Hold an accelerator module to equip it."), true);
			return;
		}
		net.minecraft.item.ItemStack previous = ship.getPropulsionModule();
		ship.setPropulsionModule(held.copy());
		player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, previous);
	}

	/** Return the propulsion module to the pilot's inventory (dropped at their feet if it's full). */
	private static void unequipPropulsion(ServerPlayerEntity player) {
		PyroShipEntity ship = pilotedShip(player);
		if (ship == null) return;
		net.minecraft.item.ItemStack current = ship.getPropulsionModule();
		if (current.isEmpty()) return;
		ship.setPropulsionModule(net.minecraft.item.ItemStack.EMPTY);
		if (!player.getInventory().insertStack(current)) {
			player.dropItem(current, false);
		}
	}

	/** Socket the held weapon into a hardpoint, returning whatever was already there to hand. */
	private static void equipSlot(ServerPlayerEntity player, com.terminaldetector.drmd.entity.ShipWeaponSlot slot) {
		PyroShipEntity ship = pilotedShip(player);
		if (ship == null) return;
		net.minecraft.item.ItemStack held = player.getMainHandStack();
		if (held.isEmpty() || !(held.getItem() instanceof com.terminaldetector.drmd.weapon.items.DescentWeaponItem)) {
			player.sendMessage(net.minecraft.text.Text.literal("§7Hold a weapon to equip it."), true);
			return;
		}
		if (ship.isSolGlider()) {
			var rack = ship.solLoadout();
			int socket = java.util.Arrays.asList(com.terminaldetector.drmd.inventory.DroneInventory.ORDER).indexOf(slot);
			if (!com.terminaldetector.drmd.inventory.FlightRack.accepts(rack, socket, held)) {
				player.sendMessage(net.minecraft.text.Text.translatable("container.drmd.drone_inventory.exclusive"), true);
				return;
			}
		}
		net.minecraft.item.ItemStack previous = ship.getWeaponSlot(slot);
		ship.setWeaponSlot(slot, held.copy());
		player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, previous);
	}

	/** Return a hardpoint's weapon to the pilot's inventory (dropped at their feet if it's full). */
	private static void unequipSlot(ServerPlayerEntity player, com.terminaldetector.drmd.entity.ShipWeaponSlot slot) {
		PyroShipEntity ship = pilotedShip(player);
		if (ship == null) return;
		net.minecraft.item.ItemStack current = ship.getWeaponSlot(slot);
		if (current.isEmpty()) return;
		ship.setWeaponSlot(slot, net.minecraft.item.ItemStack.EMPTY);
		if (!player.getInventory().insertStack(current)) {
			player.dropItem(current, false);
		}
	}

	public static void syncPlayer(ServerPlayerEntity player, DescentPlayerData data) {
        if (player.networkHandler == null) return;
        // Counts, components and menu transitions can change independently of the HUD.
        DroneLoadoutSync.sync(player);
		// Ship velocity in blocks/tick, ready for the client to move on.
		//
		// It rides this payload rather than vanilla's EntityVelocityUpdateS2CPacket for two reasons:
		// a player is never in its own entity tracker, so that packet reaches every client EXCEPT
		// the pilot's; and its wire format is a short scaled by 8000, capping at 4.09 blocks/tick,
		// which a dash overruns.
		var velocity = data.getFlightVelocity();
		double scale = 1.0 / DescentMod.TICKS_PER_SECOND;
		float speed = (float) velocity.length();
		var up = com.terminaldetector.drmd.world.LocalOrientation.getUp(player.getUuid());
		boolean foot = com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player.getUuid());
		if (foot) {
			up = com.terminaldetector.drmd.world.gravity.FootGravitySystem.getUp(player.getUuid());
		}
		PyroShipEntity ship = pilotedShip(player);
		float syncAccel = ship != null ? ship.getAccel() : data.getAccel();
		float syncDrag = ship != null ? ship.getDrag() : data.getDrag();
		float syncMaxSpeed = ship != null ? ship.getMaxSpeed() : data.getMaxSpeed();
		int syncAbTier = ship != null ? ship.getAfterburnerTier() : data.getAfterburnerTier();
		PlayerStateSync.sync(player, new SyncPayload(
				data.isEnabled(),
				data.getEnergy(), data.getEnergyMax(),
				data.getShield(), data.getShieldMax(),
				data.getRoll(), speed,
				data.getRocketSubmode(),
				data.getPreset().id,
				data.getGravyEnergy(),
				data.getDashCooldown(),
				data.getGravityFactor(),
				data.isAlwaysRun(),
				data.isFlightAssist(),
				data.isRadarEnabled(),
				foot,
				(float) up.x, (float) up.y, (float) up.z,
				(float) (velocity.x * scale), (float) (velocity.y * scale), (float) (velocity.z * scale),
				syncAccel, syncDrag, syncMaxSpeed, data.getAllocEngines(),
				syncAbTier
		));
	}
}
