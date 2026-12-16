package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import com.terminaldetector.drmd.world.level.PlanetScale;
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
import java.util.function.LongPredicate;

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
    // A small rotating service slice replaces synchronized one-second bursts.
    static final int MAX_PILOTS = 8, MAX_PACKETS = 8, MAX_READS = 16;
    static final int VISIT = 3, CRUISE_PACKETS = 12, IDLE_PACKETS = 6;
    private static int cursor;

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

    static final class Subscription {
        boolean reliefSent;
        final Delivered delivered = new Delivered();
        private final EarthSurfaceWindow earth = new EarthSurfaceWindow();
        final SurfaceInterest interest = new SurfaceInterest();
        private final long[] chart = new long[OFFSETS.length];
        private int chartCount;
        private boolean chartMoved;
        private final long[] survey = new long[(SectionKey.MAX_LEVEL + 1) * OFFSETS.length];
        private boolean started, watchesEarth, moving;
        private int lastX, lastZ, lastTick, window, packets, reads, cooldown;

        /** The tile directly beneath an orbital observer follows the radial
         * direction, not an infinitely tall column through the far hemisphere. */
        void locate(PlanetScale scale, double x, double y, double z) {
            if (scale == null) {
                chartCount = 0;
                return;
            }
            long center = SurfaceChart.under(scale,x,y,z);
            if (chartCount > 0 && chart[0] == center) return;
            int u=SectionKey.sectionX(center), v=SectionKey.sectionZ(center);
            chartMoved = true;
            chartCount = 0;
            for (int[] offset : OFFSETS)
                chart[chartCount++] = SectionKey.of(0,u+offset[0],SectionKey.sectionY(center),v+offset[1]);
        }

        int begin(int tick, int x, int z, boolean watch, int allowance) {
            int dt = tick - lastTick;
            boolean moved = x != lastX || z != lastZ || chartMoved;
            if (!started || tick - window >= 20 || tick - window < 0) {
                window = tick;
                packets = reads = 0;
                moving = !started;
            }
            if (started && dt >= 0) {
                if (dt < 2) return 0;
                if (dt < cooldown && !moved && watch == watchesEarth && !interest.hasRevisions()) return 0;
            }
            moving |= moved || watch != watchesEarth;
            int limit = moving ? CRUISE_PACKETS : IDLE_PACKETS;
            if (packets >= limit) return 0;
            int cx = SectionKey.sectionOf(x,0), cz = SectionKey.sectionOf(z,0);
            if (!started || cx != SectionKey.sectionOf(lastX,0) || cz != SectionKey.sectionOf(lastZ,0)) {
                // Coarser section borders are always also level-zero borders.
                int n = 0;
                for (int level = 0; level <= SectionKey.MAX_LEVEL; level++) {
                    int sx = SectionKey.sectionOf(x,level), sz = SectionKey.sectionOf(z,level);
                    for (int[] offset : OFFSETS)
                        survey[n++] = SectionKey.of(level, sx + offset[0], sz + offset[1]);
                }
            }
            started = true;
            chartMoved = false;
            lastX = x;
            lastZ = z;
            lastTick = tick;
            interest.move(x, z, dt);
            watchesEarth = watch;
            interest.watchEarth(watch);
            return Math.min(Math.min(limit - packets, VISIT), allowance);
        }

        int coldBudget() { return (moving ? 2 : 1) * SurfaceLookupBudget.MAX_COLD_READS - reads; }

        int survey(int budget, LongPredicate send) {
            if (budget <= 0) return 0;
            int used = send.test(chartCount == 0 ? survey[0] : chart[0]) ? 1 : 0;
            if (used < budget && interest.revision(send)) used++;
            if (chartCount > 0 && used < budget && send.test(survey[0])) used++;
            for (int i=1;i<chartCount && used<budget;i++) if (send.test(chart[i])) used++;
            // Share the pass with the Earth inset, without taking the pilot's centre tile.
            if (used < budget && watchesEarth) used += earth.send(1, send);
            for (int i = 1; i < survey.length && used < budget; i++) if (send.test(survey[i])) used++;
            if (used < budget) used += interest.extend(budget - used, send);
            return used;
        }

        void finish(int count, int requested, boolean waiting) {
            packets += count;
            reads += requested;
            cooldown = count > 0 || requested > 0 || waiting ? 2 : 10;
        }

        void changed(long key) {
            if (delivered.contains(key)) {
                interest.changed(key);
                delivered.invalidate(key);
            } else if (cooldown > 2 && (interest.observes(key) || watchesChart(key))) {
                // First observation of previously unknown terrain is not an
                // edit, but it must still wake an idle nearby viewer.
                cooldown = 2;
            }
        }

        private boolean watchesChart(long key) {
            for (int i=0;i<chartCount;i++) if (chart[i]==key) return true;
            return false;
        }
    }

	private static final SurfaceLookupBudget lookup = new SurfaceLookupBudget();
	private static final Map<UUID, Subscription> sent = new ConcurrentHashMap<>();

	private SurfaceStreamer() {}

	public static void forget(UUID player) {
		sent.remove(player);
	}

	public static void clear() {
		sent.clear();
        cursor = 0;
		lookup.reset();
		relief.clear();
	}

    /** Start the seeded overview before the first join. Only the scale and a
     * scalar seed reach the worker. No chunk request or synchronous join. */
    public static void prepareCoast(ServerWorld world) {
        if (world != null && SurfaceIngest.store() != null && PlanetScale.of(world) != null
                && ContinuumAltitudeProfile.applies(world)) relief.poll(world);
    }

    public static void tick(MinecraftServer server) {
        SurfaceStore store = SurfaceIngest.store();
        if (store == null) return;
        int tick = server.getTicks();
        var players = server.getPlayerManager().getPlayerList();
        int size = players.size();
        int packets = MAX_PACKETS, reads = MAX_READS;
        for (int n = 0; n < Math.min(size, MAX_PILOTS) && packets > 0; n++) {
            // Advance even for ineligible pilots. A busy first connection cannot
            // permanently claim the server's packet or cold-lookup budget.
            if (cursor >= size) cursor = 0;
            var player = players.get(cursor++);
            var world = player.getWorld();
            if (world.getRegistryKey() != World.OVERWORLD && world.getRegistryKey() != World.END) continue;
            var sub = sent.computeIfAbsent(player.getUuid(), id -> new Subscription());
            sub.locate(PlanetScale.of(world),player.getX(),player.getY(),player.getZ());
            boolean watch = ContinuumAltitudeProfile.earthRelativeHeight(player.getY()) >= EarthSurfaceWindow.FADE_START
                    && ContinuumAltitudeProfile.applies(world);
            int budget = sub.begin(tick, player.getBlockX(), player.getBlockZ(), watch, packets);
            if (budget == 0) continue;
            lookup.beginPlayer(store, tick, Math.min(reads, sub.coldBudget()));
            int used = pump(player, sub, budget);
            sub.finish(used, lookup.submitted(), lookup.waiting());
            packets -= used;
            reads -= lookup.submitted();
        }
    }

    private static int pump(ServerPlayerEntity player, Subscription subscription, int allowance) {
        int budget = allowance;
		// A stock superflat world has no procedural ocean beyond the loaded edge.
		// Read the generator recipe, including air gaps, without requesting any chunk.
		if (!subscription.reliefSent && budget >= 2 && player.getWorld().getRegistryKey() == World.OVERWORLD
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

        if (budget > 0 && ServerPlayNetworking.canSend(player, ModNetworking.SurfacePayload.ID))
            budget -= subscription.survey(budget, key -> deliver(player, subscription, key));
        return allowance - budget;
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
		byte[] section = lookup.packet(key);
		// Unknown data is never transmitted as air. A known empty section revokes stale observations.
		if (section == null) return false;
		ServerPlayNetworking.send(player, new ModNetworking.SurfacePayload(key, section));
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
        for (var subscription : sent.values()) subscription.changed(key);
	}
}
