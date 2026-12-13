package com.terminaldetector.drmd.world.sync;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.dungeon.FacilityReactorFight;
import com.terminaldetector.drmd.world.dungeon.ReactorAftermath;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Full column · orbit · End synchronization hub.
 *
 * <ul>
 *   <li>Persist facility breaches + meteor falls on Overworld {@link DimensionSyncState}</li>
 *   <li>Send nearby smoke to clients in its own world</li>
 *   <li>Broadcast reactor/aftermath HUD snapshot to OW / End / high orbit pilots</li>
 * </ul>
 */
public final class DimensionSync {
	private static boolean loaded;
    private static final java.util.Map<ServerPlayerEntity, ModNetworking.ReactorSyncPayload> REACTOR_VIEWERS = new WeakHashMap<>();
    private static final ModNetworking.ReactorSyncPayload EMPTY_HUD = new ModNetworking.ReactorSyncPayload(
            java.util.List.of(), java.util.List.of(), 0, 0, 0, -1, false);
	private static final Set<ServerPlayerEntity> VIEWERS_WITH_SMOKE = Collections.newSetFromMap(new WeakHashMap<>());

	private DimensionSync() {}

	/** Load persistent fight/fall state after server start clears in-memory maps. */
	public static void load(MinecraftServer server) {
		loaded = false;
		VIEWERS_WITH_SMOKE.clear();
        REACTOR_VIEWERS.clear();
		ServerWorld ow = server.getOverworld();
		if (ow == null) return;
		DimensionSyncState state = DimensionSyncState.get(ow);
		FacilityReactorFight.loadFrom(state, server);
		ReactorAftermath.loadFrom(state);
		loaded = true;
		DescentMod.LOGGER.info("Dimension sync loaded — facilities={} falls={} lastDet={}",
				state.facilities().size(), state.falls().size(), state.lastDetonationGameTime());
	}

	public static void tick(MinecraftServer server) {
		if (!loaded) return;
		ServerWorld ow = server.getOverworld();
		if (ow == null) return;

		int tick = server.getTicks();
		// Persist every second
		if (tick % 20 == 0) {
			persist(server, ow);
		}
		if (tick % SmokeSystem.SNAPSHOT_INTERVAL == 0) {
			for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) sendSmoke(player);
		}
		// Reactor HUD snapshot ~2 Hz
		if (tick % 10 == 0) {
			broadcastReactor(server);
		}
	}

	public static void persist(MinecraftServer server, ServerWorld ow) {
		DimensionSyncState state = DimensionSyncState.get(ow);
		FacilityReactorFight.saveTo(state, server);
		ReactorAftermath.saveTo(state);
	}

	public static void recordDetonation(MinecraftServer server, BlockPos at, boolean orbital) {
		ServerWorld ow = server.getOverworld();
		if (ow == null) return;
		DimensionSyncState state = DimensionSyncState.get(ow);
		state.recordDetonation(ow.getTime(), at, orbital);
		// Immediate reactor push so End pilots see the stamp
		broadcastReactor(server);
	}

	private static void sendSmoke(ServerPlayerEntity player) {
		if (player.isRemoved() || !ServerPlayNetworking.canSend(player, ModNetworking.SmokePayload.ID)) return;
		var world = player.getServerWorld();
		var nearby = SmokeSystem.visible(world, player.getEyePos());
		if (nearby.isEmpty()) {
			if (!VIEWERS_WITH_SMOKE.remove(player)) return;
		} else {
			VIEWERS_WITH_SMOKE.add(player);
		}
		var wire = new ArrayList<ModNetworking.SmokePayload.Cloud>(nearby.size());
		for (var cloud : nearby) {
			var pos = cloud.position();
			wire.add(new ModNetworking.SmokePayload.Cloud(cloud.id(), pos.x, pos.y, pos.z,
					cloud.radius(), cloud.density(), cloud.color(), cloud.conceals()));
		}
		ServerPlayNetworking.send(player, new ModNetworking.SmokePayload(world.getRegistryKey().getValue(), wire));
	}

	private static ModNetworking.ReactorSyncPayload buildReactorPayload(MinecraftServer server) {
		ServerWorld ow = server.getOverworld();
		DimensionSyncState state = DimensionSyncState.get(ow);

		ArrayList<ModNetworking.ReactorSyncPayload.Breach> breaches = new ArrayList<>();
		for (FacilityReactorFight.Facility f : FacilityReactorFight.all()) {
			if (f.phase != FacilityReactorFight.Phase.BREACH
					&& f.phase != FacilityReactorFight.Phase.ARMED) continue;
			breaches.add(new ModNetworking.ReactorSyncPayload.Breach(
					f.core.getX(), f.core.getY(), f.core.getZ(),
					f.phase.name(), f.ticksLeft, f.orbital, f.vitality.name()));
		}

		ArrayList<ModNetworking.ReactorSyncPayload.Fall> falls = new ArrayList<>();
		for (ReactorAftermath.FallView fv : ReactorAftermath.snapshotFalls()) {
			falls.add(new ModNetworking.ReactorSyncPayload.Fall(
					fv.blockX(), fv.blockZ(), fv.ticksLeft(), fv.intensity()));
		}

		BlockPos last = state.lastDetonationPos();
		return new ModNetworking.ReactorSyncPayload(
				breaches, falls,
				last != null ? last.getX() : 0,
				last != null ? last.getY() : 0,
				last != null ? last.getZ() : 0,
				state.lastDetonationGameTime(),
				state.lastDetonationOrbital());
	}

	private static void broadcastReactor(MinecraftServer server) {
        var players = server.getPlayerManager().getPlayerList();
        var ow = server.getOverworld();
        if (ow == null || players.isEmpty()) return;
        boolean active = hasLocalReactorNews(ow);
        ModNetworking.ReactorSyncPayload update = null;
        for (var player : players) {
            if (!ServerPlayNetworking.canSend(player, ModNetworking.ReactorSyncPayload.ID)) continue;
            if (needsReactorHud(player, active)) {
                if (update == null) update = buildReactorPayload(server);
                if (!update.equals(REACTOR_VIEWERS.put(player, update))) ServerPlayNetworking.send(player, update);
            } else {
                var old = REACTOR_VIEWERS.remove(player);
                if (old != null && !old.equals(EMPTY_HUD)) ServerPlayNetworking.send(player, EMPTY_HUD);
            }
        }
    }

    public static boolean needsReactorHud(ServerPlayerEntity player) {
        var overworld = player.getServerWorld().getServer().getOverworld();
        return needsReactorHud(player, overworld != null && hasLocalReactorNews(overworld));
    }

    private static boolean needsReactorHud(ServerPlayerEntity player, boolean active) {
        return player.getWorld().getRegistryKey() != World.OVERWORLD || player.getY() >= WorldLevels.SKY_TOP || active;
    }

    private static boolean hasLocalReactorNews(ServerWorld overworld) {
        if (FacilityReactorFight.activeBreaches() > 0 || ReactorAftermath.pendingFalls() > 0) return true;
        long last = DimensionSyncState.get(overworld).lastDetonationGameTime();
        return last >= 0 && overworld.getTime() - last < 20L * 60 * 10;
    }

	/** Immediate push on join so dedicated clients get smoke/reactor without waiting a tick. */
	public static void pushTo(ServerPlayerEntity player) {
		if (!loaded) return;
		MinecraftServer server = player.getServer();
		if (server == null || server.getOverworld() == null) return;
		sendSmoke(player);
		if (ServerPlayNetworking.canSend(player, ModNetworking.ReactorSyncPayload.ID)) {
            var snapshot = needsReactorHud(player) ? buildReactorPayload(server) : EMPTY_HUD;
            REACTOR_VIEWERS.put(player, snapshot);
            ServerPlayNetworking.send(player, snapshot);
        }
	}

	public static RegistryKey<World> dimKey(Identifier id) {
		return RegistryKey.of(RegistryKeys.WORLD, id);
	}

	public static Identifier dimId(ServerWorld world) {
		return world.getRegistryKey().getValue();
	}

	public static ServerWorld worldOf(MinecraftServer server, Identifier dim) {
		ServerWorld w = server.getWorld(dimKey(dim));
		return w != null ? w : server.getOverworld();
	}

	/** Distance helper for HUD — nearest breach to a player (any dim uses XZ+Y). */
	public static double distSq(Vec3d a, BlockPos b) {
		double dx = a.x - (b.getX() + 0.5);
		double dy = a.y - (b.getY() + 0.5);
		double dz = a.z - (b.getZ() + 0.5);
		return dx * dx + dy * dy + dz * dz;
	}
}
