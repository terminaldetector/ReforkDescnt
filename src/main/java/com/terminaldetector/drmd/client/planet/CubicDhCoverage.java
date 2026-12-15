package com.terminaldetector.drmd.client.planet;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * DH 3.3.4+cubic.1 stops propagating a column when its other vertical half is
 * unknown. A perfectly drawable section can therefore have no parent on disk.
 * Refine only those holes using DH's own loader, mesh builder and octant masks.
 * Never promote PARTIAL to SURFACE or write synthetic blocks into the save.
 */
public final class CubicDhCoverage {
    static final int MAX_SPLITS = 48;
    private static final int MAX_KEYS = 2048;
    private static final System.Logger LOG = System.getLogger("drmd.cubicDh");
    private static final boolean TRACE = Boolean.getBoolean("drmd.cubicDhStats");
    // Covered by the PK. Limit BEFORE filtering Y/Z so tall worlds cannot turn
    // one sparse lookup into an unbounded index scan. Skip saturated slices.
    private static final String KEYS = "SELECT PosX,PosY,PosZ FROM FullDataCubic "
            + "WHERE DetailLevel=? AND PosX BETWEEN ? AND ? LIMIT " + (MAX_KEYS + 1);

    private final MethodHandle prepare, x, y, z;
    private final int radius;
    private final AtomicBoolean dirty = new AtomicBoolean(true);
    private volatile boolean busy, closed;
    private volatile Plan published = new Plan();
    private Plan current = published;
    private long nextRead;
    private int lastX, lastY, lastZ;
    private boolean first = true;

    private CubicDhCoverage(MethodHandle prepare, MethodHandle x, MethodHandle y, MethodHandle z, int radius) {
        this.prepare = prepare;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
    }

    /** Lookup comes from the mixed-in class. No DH dependency on vanilla or a dedicated server. */
    public static CubicDhCoverage bind(MethodHandles.Lookup lookup, Object tree, Object center) {
        try {
            Class<?> type = lookup.lookupClass();
            Object provider = lookup.unreflectGetter(type.getDeclaredField("fullDataSourceProvider")).invoke(tree);
            if (!(boolean)lookup.unreflectGetter(provider.getClass().getField("cubic")).invoke(provider)) return null;
            Object repo = lookup.unreflectGetter(provider.getClass().getField("repo")).invoke(provider);
            if (!repo.getClass().getName().equals("com.seibel.distanthorizons.core.sql.repo.CubicFullDataSourceV2Repo")) return null;
            var statement = lookup.findVirtual(repo.getClass(), "createPreparedStatement",
                    MethodType.methodType(PreparedStatement.class, String.class)).bindTo(repo);
            var getInt = MethodType.methodType(int.class, Object.class);
            return new CubicDhCoverage(statement,
                    lookup.findGetter(center.getClass(), "x", int.class).asType(getInt),
                    lookup.findGetter(type, "playerBlockY", int.class).bindTo(tree),
                    lookup.findGetter(center.getClass(), "z", int.class).asType(getInt),
                    (int)lookup.findGetter(type, "blockRenderDistanceDiameter", int.class).invoke(tree) / 2);
        } catch (Throwable failure) {
            unavailable(failure);
            return null;
        }
    }

    private static void unavailable(Throwable failure) {
        if (failure instanceof Error e && !(e instanceof LinkageError)) throw e;
        LOG.log(System.Logger.Level.WARNING, "DH sparse coverage unavailable, retaining native selection", failure);
    }

    public void changed() { dirty.set(true); }
    public void close() { closed = true; }

    // Called once under DH's treeTickLock. Every recursive call sees the same plan,
    // even when the background query completes in the middle of an octree walk.
    public void begin(Object center) {
        current = published;
        if (busy || closed) return;
        long now = System.nanoTime();
        if (!first && now - nextRead < 0) return;
        try {
            int cx = (int)x.invokeExact(center), cy = (int)y.invokeExact(), cz = (int)z.invokeExact(center);
            if (!dirty.getAndSet(false) && Math.abs(cx-lastX) < 512
                    && Math.abs(cy-lastY) < 512 && Math.abs(cz-lastZ) < 512) return;
            lastX = cx;
            lastY = cy;
            lastZ = cz;
            first = false;
            nextRead = now + 2_000_000_000L;
            busy = true;
            CompletableFuture.runAsync(() -> refresh(cx, cy, cz));
        } catch (Throwable failure) {
            close();
            unavailable(failure);
        }
    }

    private void refresh(int cx, int cy, int cz) {
        try (var query = (PreparedStatement)prepare.invokeExact(KEYS)) {
            if (query == null || closed) return;
            Plan plan = read(query, cx, cy, cz, radius);
            if (!closed) {
                if (TRACE && (published.size() != plan.size() || published.size() == 0))
                    LOG.log(System.Logger.Level.INFO, "DH sparse coverage splits=" + plan.size()
                            + " center=" + cx + "," + cy + "," + cz + " radius=" + radius);
                published = plan;
            }
        } catch (Throwable failure) {
            if (!closed) {
                close();
                unavailable(failure);
            }
        } finally {
            busy = false;
        }
    }

    public int detail(long pos, int expected) { return current.detail(pos, expected); }

    static Plan read(PreparedStatement query, int cx, int cy, int cz, int radius) throws SQLException {
        var keys = new LongOpenHashSet();
        long[] slice = new long[MAX_KEYS];
        for (int level = 8; level >= 0; level--) {
            int shift = level + 6, v = Math.min(shift, 11);
            query.setInt(1, level);
            query.setInt(2, (cx - radius) >> shift);
            query.setInt(3, (cx + radius) >> shift);
            int count = 0, kept = 0;
            try (var rows = query.executeQuery()) {
                while (rows.next() && ++count <= MAX_KEYS) {
                    int y = rows.getInt(2), z = rows.getInt(3);
                    if (y < (cy - radius) >> v || y > (cy + radius) >> v
                            || z < (cz - radius) >> shift || z > (cz + radius) >> shift) continue;
                    slice[kept++] = section(level, rows.getInt(1), y, z);
                }
            }
            if (count > MAX_KEYS) break;
            for (int i = 0; i < kept; i++) keys.add(slice[i]);
        }
        return plan(keys);
    }

    static Plan plan(LongOpenHashSet keys) {
        var plan = new Plan();
        // Start with coarser cached data. A chain ends at the first existing
        // ancestor. No speculation in unseen branches, even on a huge radius.
        for (int level = 7; level >= 0; level--) {
            var it = keys.iterator();
            while (it.hasNext()) {
                long key = it.nextLong();
                if ((key & 127) != level + 6) continue;
                for (int l = level + 1; l <= 8; l++) {
                    key = parent(key);
                    if (keys.contains(key) || !plan.split.add(key)) break;
                    if (plan.size() >= MAX_SPLITS) return plan;
                }
            }
        }
        return plan;
    }

    // DH cubic keys use signed 20/16/20 coordinates and a section level offset of 6.
    static long section(int level, int x, int y, int z) {
        return 128L | (level + 6) | ((long)(x & 0xfffff) << 8)
                | ((long)(z & 0xfffff) << 28) | ((long)y << 48);
    }

    static long parent(long pos) {
        int level = (int)(pos & 127) - 6;
        int x = (int)(pos << 36 >> 44), z = (int)(pos << 16 >> 44), y = (int)(pos >> 48);
        return section(level + 1, x >> 1, level < 5 ? y >> 1 : y, z >> 1);
    }

    static final class Plan {
        private final LongOpenHashSet split = new LongOpenHashSet();
        int size() { return split.size(); }

        int detail(long pos, int expected) {
            int level = (int)(pos & 127) - 6;
            if (expected < level || (pos & 128) == 0 || split.isEmpty()) return expected;
            if (split.contains(pos)) return level - 1;
            // DH otherwise rejects siblings more than one level finer than
            // the distance target, even when their parent explicitly split.
            if (expected > level && split.contains(parent(pos))) return level;
            return expected;
        }
    }
}
