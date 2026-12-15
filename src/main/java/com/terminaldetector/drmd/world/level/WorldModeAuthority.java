package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerLifecycleEvents;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayConnectionEvents;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.BlockView;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

/** The saved Overworld generator selects the mode. Global config and the joining client never select it. */
public final class WorldModeAuthority {
    private static final String FILE = "drmd_world_profile";
    private static volatile ProfilePayload clientProfile;

    private WorldModeAuthority() {}

    public static boolean isVanilla(BlockView view) {
        if (view instanceof net.minecraft.world.chunk.WorldChunk column) view = column.getWorld();
        if (view instanceof ServerWorld serverWorld) {
            return matchesVanilla(serverWorld) || matchesVanilla(serverWorld.getServer().getOverworld());
        }
        return view instanceof World world && world.isClient && (matchesVanilla(world) || isClientVanilla());
    }

    private static boolean matchesVanilla(World world) {
        return world != null && world.getDimensionEntry().matchesKey(WorldGenerationProfile.Preset.VANILLA.dimensionType());
    }

    public static boolean hasGroundBackdrop(World world) {
        return world != null && !isVanilla(world) && !world.getDimensionEntry()
                .matchesKey(WorldGenerationProfile.Preset.INFINITY_PSYCHEDELIC.dimensionType());
    }

    private static boolean isClientVanilla() {
        var profile = clientProfile;
        return profile != null && profile.vanilla;
    }

    public static ProfilePayload clientProfile() { return clientProfile; }

    public static void setClientProfile(ProfilePayload profile) {
        clientProfile = profile != null && profile.version == WorldGenerationProfile.SCHEMA ? profile : null;
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(ProfilePayload.ID, ProfilePayload.CODEC);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> saveProfile(server.getOverworld()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!ServerPlayNetworking.canSend(handler.player, ProfilePayload.ID)) return;
            var profile = WorldGenerationProfile.readActual(server.getOverworld());
            if (profile != null) {
                ServerPlayNetworking.send(handler.player, new ProfilePayload(WorldGenerationProfile.SCHEMA,
                        (profile.scale() == null ? profile.preset().key() : profile.scale().key()).getValue(),
                        profile.mode() == WorldGenerationProfile.Mode.VANILLA,
                        profile.backend() == CubicAvailability.Backend.NATIVE_CUBIC,
                        profile.bottomY(), profile.topY()));
            }
        });
    }

    private static void saveProfile(ServerWorld overworld) {
        var actual = WorldGenerationProfile.readActual(overworld);
        if (actual == null) return;
        var snapshot = actual.encode();
        var type = new PersistentState.Type<>(() -> new SavedProfile(snapshot, true),
                (nbt, registries) -> new SavedProfile(nbt, false), null);
        var saved = overworld.getPersistentStateManager().getOrCreate(type, FILE);
        CoastStationCommand.onProfile(overworld, saved.data.getInt("ContentVersion"));
        if (!snapshot.equals(saved.data)) {
            DescentMod.LOGGER.warn("Saved Ungravity profile differs from the active dimension settings; retaining the saved profile and using the selected generator");
        }
        DescentMod.LOGGER.info("Ungravity profile {} ({}) uses {} at Y [{}..{})", snapshot.getString("PlanetaryLayout"),
                actual.mode(), actual.backend(), actual.bottomY(), actual.topY());
    }

    private static final class SavedProfile extends PersistentState {
        private final NbtCompound data;

        private SavedProfile(NbtCompound data, boolean created) {
            this.data = data.copy();
            if (created) markDirty();
        }

        @Override
        public NbtCompound writeNbt(NbtCompound out, RegistryWrapper.WrapperLookup lookup) {
            return out.copyFrom(data);
        }
    }

    public record ProfilePayload(int version, Identifier preset, boolean vanilla, boolean nativeCubic,
                                 int bottomY, int topY) implements CustomPayload {
        public static final Id<ProfilePayload> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "world_profile"));
        public static final PacketCodec<RegistryByteBuf, ProfilePayload> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeVarInt(value.version);
            buf.writeIdentifier(value.preset);
            buf.writeBoolean(value.vanilla);
            buf.writeBoolean(value.nativeCubic);
            buf.writeInt(value.bottomY);
            buf.writeInt(value.topY);
        }, buf -> new ProfilePayload(buf.readVarInt(), buf.readIdentifier(), buf.readBoolean(), buf.readBoolean(),
                buf.readInt(), buf.readInt()));
        @Override public Id<ProfilePayload> getId() { return ID; }
    }
}
