package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.World;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends observed sections to the pilots who are about to look at them.
 *
 * <p>Each connection mirrors the client's bounded packet history. Stationary pilots
 * receive only changed sections. Revisiting terrain after eviction streams it again.
 *
 * <p>What a pilot wants is a neighbourhood at each level: fine sections nearby, coarse ones far
 * out — which is the same shape the horizon's rings have, because both come from the same idea that
 * detail should fall off with distance. Three sections across at every level reaches a kilometre at
 * level 1 and thirty at level 6, comfortably past anything the horizon draws.
 */
public final class SurfaceStreamer {
	/** Sections across, per level, centred on the pilot. */
	private static final int SPAN = 3;

	/**
	 * The offsets of {@link #SPAN} squared, nearest first.
	 *
	 * <p>Nested loops visit a corner first and the centre in the middle, which is backwards: the
	 * section the pilot is standing in is the one they notice missing. The donor this pattern came
	 * from — {@code FarPlaneTwo}, see the source audit — separates the two questions deliberately: the
	 * <em>set</em> is a box, because a box is cheap to enumerate, and the <em>order</em> is Manhattan
	 * distance, because that approximates radial and gets the near ones there first. DRMD had the box
	 * and not the order.
	 *
	 * <p>Built once. It matters more the wider the span gets, and more again when a third axis is
	 * added: a cube's corner is farther from its centre than a square's.
	 */
	private static final int[][] OFFSETS = nearestFirst(SPAN);

	private static int[][] nearestFirst(int span) {
		int reach = span / 2;
		List<int[]> offsets = new ArrayList<>();
		for (int dx = -reach; dx <= reach; dx++) {
			for (int dz = -reach; dz <= reach; dz++) {
				offsets.add(new int[] { dx, dz });
			}
		}
		offsets.sort(Comparator.comparingInt(o -> Math.abs(o[0]) + Math.abs(o[1])));
		return offsets.toArray(new int[0][]);
	}
	/** At most six surface packets per pilot per pass, under 92 KiB of raw section data. */
	private static final int PER_PASS = 6;
	/** Ticks between passes. */
	private static final int INTERVAL = 20;
    private static final int EDIT_INTERVAL = 5;

	private static final EarthReliefTask relief = new EarthReliefTask();

	static final class Delivered {
		private final MemorySectionStorage.PacketWindow window = new MemorySectionStorage.PacketWindow();
		private final Set<Long> current = new HashSet<>();

		boolean contains(long key) { return current.contains(key); }

		void sent(long key) {
			Long evicted = window.received(key);
			if (evicted != null) current.remove(evicted);
			current.add(key);
		}

		void invalidate(long key) {
			// The client still holds the old bytes until a replacement arrives. Removing
			// their slot now would make the server skip the wrong key at the next eviction.
			current.remove(key);
		}
	}

	private static final class Subscription {
		boolean reliefSent;
        int spare;
		final Delivered delivered = new Delivered();
		final EarthSurfaceWindow earth = new EarthSurfaceWindow();
        final SurfaceInterest interest = new SurfaceInterest();
	}

	private static final SurfaceLookupBudget lookup = new SurfaceLookupBudget();
	private static final Map<UUID, Subscription> sent = new ConcurrentHashMap<>();

	private SurfaceStreamer() {}

	public static void forget(UUID player) {
		sent.remove(player);
	}

	public static void clear() {
		sent.clear();
		lookup.reset();
		relief.clear();
	}

	public static void tick(MinecraftServer server) {
        int tick = server.getTicks();
        if (tick % EDIT_INTERVAL != 0) return;
        boolean survey = tick % INTERVAL == 0;
        if (!survey && sent.isEmpty()) return;
		SurfaceStore store = SurfaceIngest.store();
		if (store == null) return;

		for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
			// Sections are Overworld surface; a pilot in the End is looking at the same ground.
			if (player.getWorld().getRegistryKey() != World.OVERWORLD
					&& player.getWorld().getRegistryKey() != World.END) {
				continue;
			}
            if (survey) {
                lookup.beginPlayer(store, tick);
                pump(player);
                continue;
            }
            // Only spend packets left over by the regular survey. Never repeat
            // lookahead, disk I/O or player-motion prediction between surveys.
            var subscription = sent.get(player.getUuid());
            if (subscription == null || subscription.spare == 0 || !subscription.interest.hasRevisions()) continue;
            lookup.revisionsOnly(store, tick);
            if (subscription.interest.revision(key -> deliver(player, subscription, key))) subscription.spare--;
		}
	}

	private static void pump(ServerPlayerEntity player) {
		var subscription = sent.computeIfAbsent(player.getUuid(), id -> new Subscription());
		int budget = PER_PASS;
		int px = player.getBlockX();
		int pz = player.getBlockZ();

		// A stock superflat world has no procedural ocean beyond the loaded edge.
		// Read the generator recipe, including air gaps, without requesting any chunk.
		if (!subscription.reliefSent && player.getWorld().getRegistryKey() == World.OVERWORLD
				&& ServerPlayNetworking.canSend(player, ModNetworking.ReliefPayload.ID)) {
			var world = player.getServerWorld();
			if (ContinuumAltitudeProfile.applies(world)) {
				var snapshot = relief.poll(world);
				if (snapshot != null) {
					ServerPlayNetworking.send(player, new ModNetworking.ReliefPayload(snapshot));
					subscription.reliefSent = true;
					budget -= 2;
				}
			} else {
				if (world.getChunkManager().getChunkGenerator() instanceof FlatChunkGenerator flat) {
					var snapshot = flatSurface(flat, world.getBottomY(), world.getTopY());
					if (snapshot != null) {
						ServerPlayNetworking.send(player, new ModNetworking.ReliefPayload(snapshot));
						budget--;
					}
				}
				subscription.reliefSent = true;
			}
		}

		// Share the existing packet budget with the fixed Earth window. This must also work
		// on dedicated servers, which cannot query the client's active DH renderer.
        boolean watchesEarth = ContinuumAltitudeProfile.earthRelativeHeight(player.getY()) >= EarthSurfaceWindow.FADE_START
                && ContinuumAltitudeProfile.applies(player.getWorld());
        subscription.interest.watchEarth(watchesEarth);
        if (watchesEarth) {
			budget -= subscription.earth.send(2, key -> deliver(player, subscription, key));
		}

		subscription.interest.move(px, pz);
        // Reserve at least one packet for near terrain even on an active edit stream.
        if (budget > 1 && subscription.interest.revision(key -> deliver(player, subscription, key))) budget--;

        // Fine levels first: they are what the pilot is closest to and notices missing.
		for (int level = 0; level <= SectionKey.MAX_LEVEL && budget > 0; level++) {
			int centreX = SectionKey.sectionOf(px, level);
			int centreZ = SectionKey.sectionOf(pz, level);
			for (int[] offset : OFFSETS) {
				if (budget <= 0) break;
				long key = SectionKey.of(level, centreX + offset[0], centreZ + offset[1]);
				if (deliver(player, subscription, key)) budget--;
			}
		}
        if (budget > 0) budget -= subscription.interest.extend(budget, key -> deliver(player, subscription, key));
        subscription.spare = Math.max(0, budget);
    }

    private static EarthRelief flatSurface(FlatChunkGenerator flat, int bottom, int top) {
		int y = bottom;
		net.minecraft.block.BlockState surface = null;
		int height = bottom;
		for (var layer : flat.getConfig().getLayers()) {
			if (y >= top) break;
			y = Math.min(top, y + layer.getThickness());
			if (layer.getThickness() > 0 && !layer.getBlockState().isAir()) {
				height = y;
				surface = layer.getBlockState();
			}
		}
		if (surface == null || height <= Short.MIN_VALUE || height > Short.MAX_VALUE) return null;
		var colour = surface.getMapColor(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
		return EarthRelief.flat(height, colour == null ? 0x4c7638 : colour.color & 0xffffff);
	}

	private static boolean deliver(ServerPlayerEntity player, Subscription subscription, long key) {
		if (subscription.delivered.contains(key)) return false;
		SurfaceSection section = lookup.read(key);
		// Unknown data is never transmitted as air. A known empty section revokes stale observations.
		if (section == null) return false;
		if (!ServerPlayNetworking.canSend(player, ModNetworking.SurfacePayload.ID)) return false;
		ServerPlayNetworking.send(player, new ModNetworking.SurfacePayload(key, section.toBytes()));
		subscription.delivered.sent(key);
        subscription.interest.delivered(key);
		return true;
	}

	/**
	 * Forget a section for everyone, so the next pass sends it again.
	 *
	 * <p>Ingestion calls this after installing new level-0 data, and the parent rebuild calls it
	 * after each changed coarser section is ready to send.
	 */
	public static void invalidate(long key) {
		lookup.invalidate(key);
		for (var subscription : sent.values()) {
			if (subscription.delivered.contains(key)) subscription.interest.changed(key);
            subscription.delivered.invalidate(key);
		}
	}
}
