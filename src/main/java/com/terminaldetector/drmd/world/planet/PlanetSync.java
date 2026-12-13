package com.terminaldetector.drmd.world.planet;

import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.gen2.MacroEntry;
import com.terminaldetector.drmd.world.gen2.MacroWorld;
import com.terminaldetector.drmd.world.scar.ScarMapState;
import com.terminaldetector.drmd.world.sync.DimensionSyncState;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells clients what they need to draw the distant world: the seed, where it is burnt, and what has
 * been built on it.
 *
 * <p>The server tracks queue membership as well as history. Draining the last
 * pending event must clear its marker even if the scar count has not changed.
 */
public final class PlanetSync {
	private static final int CHECK_INTERVAL = 20;
	private static long lastScars = -1, lastLandings = -1;
	private static ModNetworking.PlanetPayload lastSent;

	private PlanetSync() {}

	public static void reset() {
		lastScars = lastLandings = -1;
		lastSent = null;
		AuthoredOrbitalCatalogue.reset();
	}

	public static void pushTo(ServerPlayerEntity player) {
		MinecraftServer server = player.getServer();
		if (server == null) return;
		ServerWorld world = server.getOverworld();
		if (world == null) return;
		var payload = snapshot(world.getSeed(), ScarMapState.get(world),
				DimensionSyncState.get(world), landmarks(world));
		// A join may see a short-lived pending target between two equal broadcasts.
		if (!payload.equals(lastSent)) lastSent = null;
		ServerPlayNetworking.send(player, payload);
	}

	public static void tick(MinecraftServer server) {
		if (server.getTicks() % CHECK_INTERVAL != 0 || server.getPlayerManager().getPlayerList().isEmpty()) return;
		ServerWorld world = server.getOverworld();
		if (world == null) return;
		var scars = ScarMapState.get(world);
		var sync = DimensionSyncState.get(world);
		boolean changed = lastSent == null || scars.mapRevision() != lastScars || sync.landingRevision() != lastLandings;
		if (!changed && server.getTicks() % 100 != 0) return;
		var marks = landmarks(world);
		if (!changed && marks.equals(lastSent.landmarks())) return;
		lastScars = scars.mapRevision();
		lastLandings = sync.landingRevision();
		var payload = snapshot(world.getSeed(), scars, sync, marks);
		if (payload.equals(lastSent)) return;
		lastSent = payload;
		for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList())
			ServerPlayNetworking.send(player, payload);
	}

	/** Aggregate coincident targets without touching either authoritative queue. */
	static ModNetworking.PlanetPayload snapshot(long seed, ScarMapState scars, DimensionSyncState sync,
			List<ModNetworking.PlanetPayload.Landmark> marks) {
		var pending = new java.util.TreeSet<Long>();
		for (var landing : sync.pendingTargets()) {
			if (pending.size() == ModNetworking.PlanetPayload.MAX_PENDING) break;
			addTarget(pending, landing.x(), landing.z());
		}
		for (long key : scars.pendingCells()) {
			if (pending.size() == ModNetworking.PlanetPayload.MAX_PENDING) break;
			addTarget(pending, (key >> 32) * ScarMapState.CELL + ScarMapState.CELL / 2,
					(long) (int) key * ScarMapState.CELL + ScarMapState.CELL / 2);
		}
		int limit = ModNetworking.PlanetPayload.MAX_SCARS - pending.size();
		var cells = new ArrayList<Long>(Math.min(scars.size(), limit));
		// Retain recent events when the permanent history exceeds the packet budget.
		int skip = Math.max(0, scars.size() - limit);
		for (long key : scars.cells()) if (skip-- <= 0) cells.add(key);
		return new ModNetworking.PlanetPayload(seed, cells, marks, List.copyOf(pending));
	}

	private static void addTarget(java.util.Set<Long> out, long x, long z) {
		if (Math.abs(x) <= 29_999_980 && Math.abs(z) <= 29_999_980)
			out.add((x << 32) | (z & 0xffffffffL));
	}

	/**
	 * The catalogue, as silhouettes.
	 *
	 * <p>Only what stands up out of the ground is worth sending. A rift is a hole and the fauna
	 * moves, so both are dropped here rather than on the client — a landmark nobody can draw is
	 * bytes on the wire for nothing.
	 */
	private static List<ModNetworking.PlanetPayload.Landmark> landmarks(ServerWorld world) {
		List<ModNetworking.PlanetPayload.Landmark> out = new ArrayList<>();
        // Only these persisted, loaded-certified records may assert the new exact voxel kinds.
        for(var entry:AuthoredOrbitalCatalogue.visible(world)){
            var object=entry.object();var centre=object.centre();boolean station=object.shape()==OrbitalObjectGeometry.Shape.STATION;
            var kind=station?MacroEntry.Kind.ORBITAL_STATION:MacroEntry.Kind.ASTEROID;
            out.add(new ModNetworking.PlanetPayload.Landmark(centre.x(),centre.y(),centre.z(),object.sizeX(),object.sizeY(),object.sizeZ(),station?0xa8b6bc:0x70777d,kind.ordinal()));
        }
		for (MacroEntry entry : MacroWorld.all()) {
			if (out.size() >= ModNetworking.PlanetPayload.MAX_LANDMARKS) break;
			if (!standsUp(entry.kind)||entry.kind==MacroEntry.Kind.ORBITAL_STATION||entry.kind==MacroEntry.Kind.ASTEROID) continue;
			out.add(new ModNetworking.PlanetPayload.Landmark(
					entry.center.getX(), entry.center.getY(), entry.center.getZ(),
					entry.sizeX, entry.sizeY, entry.sizeZ,
					entry.colorRgb, entry.kind.ordinal()));
		}
		return out;
	}

	private static boolean standsUp(MacroEntry.Kind kind) {
		return switch (kind) {
			case RIFT, CANYON, WORM, SWARM, KEEPER, UFO -> false;
			default -> true;
		};
	}
}
