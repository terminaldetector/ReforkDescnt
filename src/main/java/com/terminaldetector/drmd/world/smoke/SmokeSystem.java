package com.terminaldetector.drmd.world.smoke;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereBand;
import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class SmokeSystem {
    public enum Source {
        TNT(0x666666), FIRE(0x554433), ENGINE(0x888888, false, .05), REACTOR(0x336655, true, .12),
        DAMAGE(0x666666), VOLCANO(0x343434, true, .12), INDUSTRIAL(0x666666), BOMB_TRAIL(0x554433, false, .02),
        STEAM(0xc1d6dc, false, .09);

        final int color;
        final boolean conceals;
        final Vec3d defaultDrift;

        Source(int color) { this(color, true, .09); }

        Source(int color, boolean conceals, double rise) {
            this.color = color;
            this.conceals = conceals;
            this.defaultDrift = new Vec3d(0, rise, 0);
        }
    }

    public static final int SNAPSHOT_INTERVAL = 5;
    public static final int MAX_VISIBLE = 24;
    public static final double MAX_VIEW_DISTANCE = 384;
    private static final Map<ServerWorld, Clouds> WORLDS = new WeakHashMap<>();

    public record Sample(long id, Vec3d position, float radius, float density, int color, boolean conceals) {
        public Sample(long id, Vec3d position, float radius, float density, int color) {
            this(id, position, radius, density, color, true);
        }
    }

    private static final class Cloud {
        long id;
        Source source;
        double x, y, z;
        double driftX, driftY, driftZ;
        Sample snapshot;
        float radius;
        float density;
        int life, weatherPhase;

        void reset(long id, Source source, Vec3d position, Vec3d drift, float radius, float density, int life) {
            snapshot = null;
            this.id = id;
            this.source = source;
            x = position.x;
            y = position.y;
            z = position.z;
            driftX = drift.x;
            driftY = drift.y;
            driftZ = drift.z;
            this.radius = radius;
            this.density = density;
            this.life = life;
        }

        boolean tick(ServerWorld world) {
            if (--life <= 0) return true;
            var band = AtmosphereBand.at(world, x, y, z);
            x += driftX;
            y += driftY;
            z += driftZ;
            double drag, lift;
            if (band == AtmosphereBand.NEAR_SPACE) {
                radius = Math.min(24f, radius + .04f);
                drag = .98;
                lift = 0;
            } else {
                radius = Math.min(24f, radius + .02f * (1.2f - band.airDrag));
                drag = .96f * band.airDrag + .02;
                lift = .01 * (1.1 - band.airDrag);
            }
            driftX *= drag;
            driftY = driftY * drag + lift;
            driftZ *= drag;
            snapshot = null;
            return false;
        }

        Sample sample() {
            if (snapshot == null) {
                snapshot = new Sample(id, new Vec3d(x, y, z), radius, effectiveDensity(), source.color, source.conceals);
            }
            return snapshot;
        }

        float effectiveDensity() {
            return density * Math.min(1f, life / 20f);
        }
    }

    static final class Clouds {
        static final int MAX_PLUMES = 24;
        static final int MAX_PUFFS = 72;
        static final int PLUMES_PER_TICK = 8;
        static final int PUFFS_PER_TICK = 16;
        private static final double CONCEALMENT_THRESHOLD = .65;
        private static final double CONTACT_RANGE_SQUARED = 4;

        private final ArrayDeque<Cloud> plumes = new ArrayDeque<>();
        private final ArrayDeque<Cloud> puffs = new ArrayDeque<>();
        private final ArrayDeque<Cloud> recycled = new ArrayDeque<>();
        // Scratch for one server-thread query. Only immutable Samples escape to the network.
        private final Cloud[] nearest = new Cloud[MAX_VISIBLE];
        private final double[] distances = new double[MAX_VISIBLE];
        // Cosmetic only: identical exhausts and spray in one small volume need one sprite per tick.
        private final Cloud[] freshDecorations = new Cloud[PUFFS_PER_TICK];
        private int decorationCount;
        private long sequence, budgetTick = Long.MIN_VALUE;
        private int plumeBirths, puffBirths;
        private final int[] weatherLoad = new int[SNAPSHOT_INTERVAL];
        private boolean viewDirty = true;
        private double viewMinX, viewMinY, viewMinZ, viewMaxX, viewMaxY, viewMaxZ;

        // All sight queries between simulation changes share one conservative world-space
        // envelope and a compact list. Exhaust and steam never reach the segment solver.
        private final Cloud[] cover = new Cloud[MAX_PLUMES + MAX_PUFFS];
        private boolean coverDirty;
        private int coverCount;
        private static final int INDEX_AFTER = 8;
        private static final int REPEAT_AFTER = 2;
        private static final int BUSY_SCENE = 4;
        private static final int INDEX_MIN = 24;
        private int sightQueries, indexAfter;
        private boolean indexed;
        private final SightIntervals[] intervals = new SightIntervals[(cover.length + 63) / 64];
        private double minX, minY, minZ, maxX, maxY, maxZ;

        void emit(long tick, Vec3d position, Source source, float radius, float density, int lifetime, Vec3d drift) {
            emit(null, tick, position, source, radius, density, lifetime, drift);
        }

        private void emit(ServerWorld world, long tick, Vec3d position, Source source, float radius, float density, int lifetime, Vec3d drift) {
            if (tick != budgetTick) {
                budgetTick = tick;
                Arrays.fill(freshDecorations, 0, decorationCount, null);
                plumeBirths = puffBirths = decorationCount = 0;
            }
            boolean plume = source == Source.TNT || source == Source.REACTOR || source == Source.VOLCANO;
            if (plume ? plumeBirths >= PLUMES_PER_TICK : puffBirths >= PUFFS_PER_TICK) return;
            int life = (int) (lifetime * AtmosphereBand.at(world, position.x, position.y, position.z).smokeLifeScale());
            if (life <= 0) return;
            Vec3d initialDrift = drift != null ? drift : source.defaultDrift;
            float boundedRadius = Math.min(24f, radius);
            if (!source.conceals) {
                for (int i = decorationCount - 1; i >= 0; i--) {
                    Cloud other = freshDecorations[i];
                    if (other.source == source && other.radius == boundedRadius && other.density == density
                            && other.life == life && position.squaredDistanceTo(other.x, other.y, other.z) <= .25
                            && initialDrift.squaredDistanceTo(other.driftX, other.driftY, other.driftZ) <= .0025) return;
                }
            }
            if (plume) plumeBirths++;
            else puffBirths++;
            var clouds = plume ? plumes : puffs;
            boolean evict = clouds.size() >= (plume ? MAX_PLUMES : MAX_PUFFS);
            var cloud = evict ? clouds.removeFirst() : recycled.pollLast();
            if (evict) weatherLoad[cloud.weatherPhase]--;
            if (cloud == null) cloud = new Cloud();
            // A decorative puff can evict the oldest concealing puff before the next tick.
            if (source.conceals || cloud.source != null && cloud.source.conceals) coverDirty = true;
            cloud.reset(++sequence, source, position, initialDrift, boundedRadius, density, life);
            // One weather sample can walk 32 roof blocks. An id-based phase can
            // concentrate every surviving cloud into one tick after uneven expiry.
            // The least loaded slot has at most floor((capacity-1) / interval)
            // occupants before this insertion. Keep each cloud's cadence stable.
            int phase = Math.floorMod(-sequence, SNAPSHOT_INTERVAL);
            for (int i = 0; i < SNAPSHOT_INTERVAL; i++)
                if (weatherLoad[i] < weatherLoad[phase]) phase = i;
            cloud.weatherPhase = phase;
            weatherLoad[phase]++;
            viewDirty = true;
            clouds.addLast(cloud);
            if (!source.conceals) freshDecorations[decorationCount++] = cloud;
        }

        void tick() { tick(null); }

        private void tick(ServerWorld world) {
            if (size() == 0) return;
            viewDirty = true;
            if (coverCount > 0) coverDirty = true;
            int phase = world == null ? -1 : Math.floorMod(world.getTime(), SNAPSHOT_INTERVAL);
            if (phase >= 0 && (weatherLoad(phase) == 0 ||
                    com.terminaldetector.drmd.world.level.PlanetScale.of(world) == null)) phase = -1;
            var wind = phase < 0 ? null : new RegionalWeather.WindBatch(world);
            advance(plumes, wind, phase, world);
            advance(puffs, wind, phase, world);
        }

        int weatherLoad(int phase) { return weatherLoad[phase]; }

        private void advance(ArrayDeque<Cloud> active, RegionalWeather.WindBatch weather, int phase, ServerWorld world) {
            for (int remaining = active.size(); remaining > 0; remaining--) {
                var cloud = active.removeFirst();
                // Stagger samples across the existing smoke snapshot interval. No extra particles.
                if (weather != null && cloud.life > 1 && cloud.weatherPhase == phase) {
                    var wind = weather.wind(new Vec3d(cloud.x, cloud.y, cloud.z));
                    cloud.driftX += wind.x * .009;
                    cloud.driftY += wind.y * .009;
                    cloud.driftZ += wind.z * .009;
                }
                if (cloud.tick(world)) {
                    weatherLoad[cloud.weatherPhase]--;
                    cloud.snapshot = null;
                    recycled.addLast(cloud);
                } else active.addLast(cloud);
            }
        }

        int size() { return plumes.size() + puffs.size(); }

        private void indexCover(ArrayDeque<Cloud> clouds) {
            for (var cloud : clouds) {
                if (!cloud.source.conceals) continue;
                // Keep zero-radius entries so growth on the next tick still invalidates cover.
                double r = cloud.radius > 0 ? cloud.radius : 0;
                if (cloud.x - r < minX) minX = cloud.x - r;
                if (cloud.y - r < minY) minY = cloud.y - r;
                if (cloud.z - r < minZ) minZ = cloud.z - r;
                if (cloud.x + r > maxX) maxX = cloud.x + r;
                if (cloud.y + r > maxY) maxY = cloud.y + r;
                if (cloud.z + r > maxZ) maxZ = cloud.z + r;
                cover[coverCount++] = cloud;
            }
        }

        boolean obscures(Vec3d from, Vec3d to) {
            if (size() == 0) return false;
            double dx = to.x - from.x;
            double dy = to.y - from.y;
            double dz = to.z - from.z;
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            if (distanceSquared <= CONTACT_RANGE_SQUARED || !Double.isFinite(distanceSquared)) return false;
            if (coverDirty) {
                // A moving cloud invalidates the masks, but a busy area usually
                // stays busy. Only the query count survives a cover change.
                indexAfter = sightQueries >= BUSY_SCENE ? REPEAT_AFTER : INDEX_AFTER;
                indexed = false;
                coverCount = sightQueries = 0;
                minX = minY = minZ = Double.POSITIVE_INFINITY;
                maxX = maxY = maxZ = Double.NEGATIVE_INFINITY;
                indexCover(plumes);
                indexCover(puffs);
                coverDirty = false;
            }
            if (coverCount == 0
                    || Math.max(from.x, to.x) < minX || Math.min(from.x, to.x) > maxX
                    || Math.max(from.y, to.y) < minY || Math.min(from.y, to.y) > maxY
                    || Math.max(from.z, to.z) < minZ || Math.min(from.z, to.z) > maxZ) return false;
            // With just a few observers, the compact list is cheaper. Build at most
            // once between cover changes, and only for queries reaching this envelope.
            if (coverCount >= INDEX_MIN && sightQueries < INDEX_AFTER && ++sightQueries == indexAfter) {
                indexed = true;
                for (int base = 0; base < coverCount; base += 64) {
                    int word = base >>> 6;
                    if (intervals[word] == null) intervals[word] = new SightIntervals();
                    intervals[word].build(cover, base, Math.min(base + 64, coverCount),
                            minX, minY, minZ, maxX, maxY, maxZ);
                }
            }
            double length = Math.sqrt(distanceSquared);
            double ux = dx / length;
            double uy = dy / length;
            double uz = dz / length;
            double depth = 0;
            for (int base = 0; base < coverCount; base += 64) {
                long candidates = indexed
                        ? intervals[base >>> 6].query(from, to)
                        : -1L >>> (64 - Math.min(64, coverCount - base));
                // Ascending bits preserve the original order of optical depth additions.
                for (; candidates != 0; candidates &= candidates - 1) {
                    int i = base + Long.numberOfTrailingZeros(candidates);
                    var cloud = cover[i];
                    double radius = cloud.radius;
                    if (radius <= 0) continue;
                    double x = cloud.x - from.x;
                    double y = cloud.y - from.y;
                    double z = cloud.z - from.z;
                    double along = x * ux + y * uy + z * uz;
                    if (along <= -radius || along >= length + radius) continue;
                    double lateralX = x - along * ux;
                    double lateralY = y - along * uy;
                    double lateralZ = z - along * uz;
                    double radiusSquared = radius * radius;
                    double lateralSquared = lateralX * lateralX + lateralY * lateralY + lateralZ * lateralZ;
                    if (lateralSquared >= radiusSquared) continue;
                    double halfChord = Math.sqrt(radiusSquared - lateralSquared);
                    double chord = Math.min(length, along + halfChord) - Math.max(0, along - halfChord);
                    if (chord <= 0) continue;
                    depth += cloud.effectiveDensity() * (chord / (2 * radius)) * (1 - lateralSquared / radiusSquared);
                    if (depth >= CONCEALMENT_THRESHOLD) return true;
                }
            }
            return false;
        }

        /** Three inclusive projections, one bit per cloud. A start before the
         * ray's upper bin and an end after its lower bin are both necessary.
         * Bin edges can only add candidates. The chord test still decides cover. */
        private static final class SightIntervals {
            private static final int BINS = 16;
            private final long[] starts = new long[3 * BINS], ends = new long[3 * BINS];
            private double x, y, z, sx, sy, sz;

            private static int bin(double value, double origin, double scale) {
                return Math.clamp((int)((value - origin) * scale), 0, BINS - 1);
            }

            private void insert(int offset, double centre, double radius, double origin, double scale, long bit) {
                starts[offset + bin(centre - radius, origin, scale)] |= bit;
                ends[offset + bin(centre + radius, origin, scale)] |= bit;
            }

            void build(Cloud[] clouds, int base, int limit, double minX, double minY, double minZ,
                       double maxX, double maxY, double maxZ) {
                Arrays.fill(starts, 0);
                Arrays.fill(ends, 0);
                x = minX; y = minY; z = minZ;
                sx = BINS / Math.max(.001, maxX - x);
                sy = BINS / Math.max(.001, maxY - y);
                sz = BINS / Math.max(.001, maxZ - z);
                for (int i = base; i < limit; i++) {
                    var cloud = clouds[i];
                    double r = cloud.radius;
                    if (r <= 0) continue;
                    long bit = 1L << (i - base);
                    insert(0, cloud.x, r, x, sx, bit);
                    insert(BINS, cloud.y, r, y, sy, bit);
                    insert(2 * BINS, cloud.z, r, z, sz, bit);
                }
                for (int axis = 0; axis < 3 * BINS; axis += BINS) {
                    for (int j = 1; j < BINS; j++) {
                        starts[axis + j] |= starts[axis + j - 1];
                        ends[axis + BINS - 1 - j] |= ends[axis + BINS - j];
                    }
                }
            }

            private long overlap(int offset, double a, double b, double origin, double scale) {
                return starts[offset + bin(Math.max(a, b), origin, scale)]
                        & ends[offset + bin(Math.min(a, b), origin, scale)];
            }

            long query(Vec3d a, Vec3d b) {
                return overlap(0, a.x, b.x, x, sx)
                        & overlap(BINS, a.y, b.y, y, sy)
                        & overlap(2 * BINS, a.z, b.z, z, sz);
            }
        }

        List<Sample> visible(Vec3d viewer) {
            if (size() == 0) return List.of();
            // The first viewer builds a conservative visibility box during the
            // normal scan. Distant viewers then skip both queues for this snapshot.
            if (viewDirty) {
                viewMinX = viewMinY = viewMinZ = Double.POSITIVE_INFINITY;
                viewMaxX = viewMaxY = viewMaxZ = Double.NEGATIVE_INFINITY;
            } else if (viewer.x < viewMinX || viewer.x > viewMaxX
                    || viewer.y < viewMinY || viewer.y > viewMaxY
                    || viewer.z < viewMinZ || viewer.z > viewMaxZ) return List.of();
            int size = collectNearby(plumes, viewer, 0);
            size = collectNearby(puffs, viewer, size);
            viewDirty = false;
            if (size == 0) return List.of();
            var samples = new ArrayList<Sample>(size);
            for (int i = 0; i < size; i++) samples.add(nearest[i].sample());
            return samples;
        }

        // Stable upper-bound insertion retains plume priority on ties, even at the cutoff.
        private int collectNearby(ArrayDeque<Cloud> clouds, Vec3d viewer, int size) {
            for (Cloud cloud : clouds) {
                double range = viewDistance(cloud.radius);
                if (viewDirty) {
                    viewMinX = Math.min(viewMinX, cloud.x - range);
                    viewMinY = Math.min(viewMinY, cloud.y - range);
                    viewMinZ = Math.min(viewMinZ, cloud.z - range);
                    viewMaxX = Math.max(viewMaxX, cloud.x + range);
                    viewMaxY = Math.max(viewMaxY, cloud.y + range);
                    viewMaxZ = Math.max(viewMaxZ, cloud.z + range);
                }
                double d = viewer.squaredDistanceTo(cloud.x, cloud.y, cloud.z);
                if (!(d <= range * range)) continue;
                // Dense exhaust must not evict a plume covering the viewer from
                // the HUD snapshot. Within either group preserve nearest-first order.
                if (cloud.source.conceals && d < 4.0 * cloud.radius * cloud.radius)
                    d -= MAX_VIEW_DISTANCE * MAX_VIEW_DISTANCE + 1;
                if (size == MAX_VISIBLE && d >= distances[size - 1]) continue;
                int low = 0, high = size;
                while (low < high) {
                    int mid = (low + high) >>> 1;
                    if (d < distances[mid]) high = mid;
                    else low = mid + 1;
                }
                if (size < MAX_VISIBLE) size++;
                int shift = size - low - 1;
                if (shift > 0) {
                    System.arraycopy(nearest, low, nearest, low + 1, shift);
                    System.arraycopy(distances, low, distances, low + 1, shift);
                }
                nearest[low] = cloud;
                distances[low] = d;
            }
            return size;
        }
    }

    private SmokeSystem() {}

    public static double viewDistance(float radius) {
        return Math.min(MAX_VIEW_DISTANCE, 48 + radius * 24);
    }

    public static void clear() { WORLDS.clear(); }

    public static boolean hasClouds() {
        if (WORLDS.isEmpty()) return false;
        for (var clouds : WORLDS.values()) if (clouds.size() != 0) return true;
        return false;
    }

    public static void tick(MinecraftServer server) {
        if (WORLDS.isEmpty()) return;
        for (ServerWorld world : server.getWorlds()) {
            var clouds = WORLDS.get(world);
            if (clouds != null) clouds.tick(world);
        }
    }

    public static int count(ServerWorld world) {
        var clouds = WORLDS.get(world);
        return clouds == null ? 0 : clouds.size();
    }

    public static List<Sample> visible(ServerWorld world, Vec3d viewer) {
        var clouds = WORLDS.get(world);
        return clouds == null ? List.of() : clouds.visible(viewer);
    }

    /** Whether server-owned smoke conceals a sight segment. Terrain occlusion is handled by the caller. */
    public static boolean obscures(ServerWorld world, Vec3d from, Vec3d to) {
        if (!world.getServer().isOnThread()) return false;
        var clouds = WORLDS.get(world);
        return clouds != null && clouds.obscures(from, to);
    }

    public static void emit(ServerWorld world, Vec3d pos, Source source, float radius, float density, int lifeTicks) {
        emit(world, pos, source, radius, density, lifeTicks, null);
    }

    public static void emit(ServerWorld world, Vec3d pos, Source source, float radius, float density, int lifeTicks, Vec3d drift) {
        if (!world.getServer().isOnThread() || (!source.conceals && world.getPlayers().isEmpty())) return;
        WORLDS.computeIfAbsent(world, ignored -> new Clouds())
                .emit(world, world.getServer().getTicks(), pos, source, radius, density, lifeTicks, drift);
    }

    public static void emitExplosion(ServerWorld world, Vec3d pos, float power) {
        emit(world, pos, Source.TNT, 2f + power, .8f, 80 + (int) (power * 12));
    }
}
