package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.planet.PlanetMap;
import com.terminaldetector.drmd.world.store.EarthRelief;
import com.terminaldetector.drmd.world.store.EarthSurfaceWindow;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SurfaceChart;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Seed, scars, catalogued landmarks and the built field for the voxel horizon. */
public final class PlanetClientState {
	public static final PlanetClientState INSTANCE = new PlanetClientState();

	// A dimension key or seed alone can match an earlier connection or a discarded client world.
	private record Coast(WeakReference<ClientWorld> world, BlockPos center) {}
	private volatile Coast coast;

	public BlockPos coastStation() {
		Coast current = coast;
		if (current == null) return null;
		var active = MinecraftClient.getInstance().world;
		return active != null && active == current.world.get() ? current.center : null;
	}

	public void acceptCoast(ClientWorld world, BlockPos center) {
		coast = world != null && World.OVERWORLD.equals(world.getRegistryKey()) && center != null
				? new Coast(new WeakReference<>(world), center.toImmutable()) : null;
	}

	private volatile long seed;
	private volatile EarthRelief relief;

	public OptionalLong coastSalt(PlanetScale expected) {
		var current = relief;
		return current == null ? OptionalLong.empty() : current.coastSalt(expected);
	}

	public synchronized void acceptRelief(EarthRelief value) {
		relief = value;
		invalidate();
	}
	private volatile boolean hasSeed;
	/**
	 * Concurrent because the build reads it from a worker thread while the network thread writes it.
	 * It was a plain {@code HashSet}, which was already a race the moment the build stopped being
	 * something only the render thread did.
	 */
	private final Set<Long> scars = ConcurrentHashMap.newKeySet();
	private volatile PendingImpactMap pending = PendingImpactMap.EMPTY;
	private volatile List<HorizonLandmark> landmarks = List.of();
    /** Membership is rebuilt only when a server catalogue packet changes, never by a frame scan. */
    private volatile Set<HorizonLandmark> landmarkMembership=Set.of();
	/** The field currently drawable. May be one rebuild out of date — see the accessor below. */
	private volatile PlanetSurfaceMesh mesh;
    private volatile HorizonChart chart;
	/** The data under the field changed, so rebuild even if the geometry still fits the eye. */
	private volatile boolean dirty;
    // Guarded by this. Pin the pre-edit sections until a complete field is published.
    private MeshSurfaceReader activeReader;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet changedTiles =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private boolean fullRefresh = true;

    int session() { return worldEpoch.get(); }
    /** Global revision for external readers. Mesh builds track their own footprint. */
	private final AtomicInteger generation = new AtomicInteger();
	private long earthRevision;
    private final AtomicInteger worldEpoch = new AtomicInteger();
	private final AtomicBoolean building = new AtomicBoolean();

	/**
	 * One thread, daemon, below normal priority.
	 *
	 * <p>One because there is one field: a second concurrent build would describe the same eye and be
	 * thrown away. Daemon so it can never hold the game open. Named so it is obvious in a profiler
	 * whose thread this is — the same reason the engine in {@code docs/source-audit/algorithm-map.md}
	 * names its own {@code region-gen} pool.
	 */
	private static final ExecutorService BUILDER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "drmd-horizon");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 2);
		return thread;
	});
	/** Sections the server has sent — the world as actually seen, where it has been seen. */
	private final PlanetSurveyTiles survey = new PlanetSurveyTiles();
    public PlanetSurveyTiles survey() { return survey; }
    public synchronized PlanetSurveyTiles surveyAt(PlanetScale scale, double x, double y, double z) {
        survey.focus(SurfaceChart.under(scale,x,y,z), observed::peek);
        return survey;
    }
    private final RecentSurfaceTiles recent = new RecentSurfaceTiles();
	private volatile StreamedObservations observed = new StreamedObservations();

	private PlanetClientState() {}

	/**
	 * Server snapshot: the seed, which cells a reactor burned, and what has been built.
	 *
	 * <p>The surface itself follows from the seed, so this arrives once on join and again only when
	 * one of the other two changes — where the map it replaces streamed six hundred cells of height
	 * and tint every player tick.
	 */
	public void apply(long seed, List<Long> scarCells, List<HorizonLandmark> marks) {
		apply(seed, scarCells, marks, List.of());
	}

	public synchronized void apply(long seed, List<Long> scarCells, List<HorizonLandmark> marks, List<Long> targets) {
		boolean changed = false;
		if (!pending.matches(targets)) {
			var next = targets.isEmpty() ? PendingImpactMap.EMPTY : new PendingImpactMap(targets);
			if (!pending.sameEarth(next)) earthRevision++;
			changed = !pending.sameTints(next);
			pending = next;
		}
		if (this.seed != seed || !hasSeed) {
            worldEpoch.incrementAndGet();
			mesh = null;
			// Sections can arrive before the first seed snapshot of this session.
			// Disconnect clears the previous session; only a known seed replacement
			// invalidates observations that have already been accepted here.
			if (hasSeed) {
				relief = null;
				survey.clear();
				recent.clear();
				observed = new StreamedObservations();
				earthRevision++;
			}
			this.seed = seed;
			this.hasSeed = true;
			changed = true;
		}
		if (scars.size() != scarCells.size() || !scars.containsAll(scarCells)) {
			scars.clear();
			scars.addAll(scarCells);
			changed = true;
		}
		if (!landmarks.equals(marks)) {
			landmarks = List.copyOf(marks);
            landmarkMembership=Set.copyOf(marks);
			changed = true;
		}
		if (changed) invalidate();
	}

	/**
	 * The data under the field changed.
	 *
	 * <p>Deliberately does <em>not</em> drop the field. Dropping it left the horizon blank until the
	 * next build finished, which was invisible while that build happened inside the frame and would
	 * be a hole in the sky now that it does not. The old field stays on screen — one rebuild out of
	 * date on a backdrop kilometres away is not something a pilot can see — and the flag makes the
	 * next frame ask for a new one.
	 */
	private void invalidate() {
        fullRefresh = true;
        activeReader = null;
        changedTiles.clear();
		dirty = true;
		generation.incrementAndGet();
	}

	/** A section arrived. Anything already built is stale, because the ground under it changed. */
	public synchronized void acceptSection(long key, byte[] data) {
		if ((!SectionKey.isColumn(key) && SurfaceChart.tag(key)==0) || SectionKey.level(key) > SectionKey.MAX_LEVEL) return;
		SurfaceSection section = SurfaceSection.fromBytes(data);
		if (section == null) return;
		var previous = observed.peek(key);
        boolean unchanged = section.sameData(previous);
        var reader = fullRefresh ? null : activeReader;
        if (!unchanged && reader != null) reader.preserve(key,previous);
        // Retransmission renews the server-matched window without a redundant rebuild.
		long expired = observed.put(key, section, reader);
        if (expired != Long.MIN_VALUE) {
            recent.remove(expired);
            survey.expire(expired);
        }
		// An unchanged packet can still restore an atlas slot evicted by distant flight.
		survey.receive(key, section, unchanged);
		if (unchanged) return;
		long evicted = SectionKey.isColumn(key) ? recent.received(key, section) : Long.MIN_VALUE;
        if (EarthSurfaceWindow.contains(key)) earthRevision++;
        if (!fullRefresh) {
            // External consumers (maps, Earth) still see this revision. If no build
            // is in flight the current mesh tells us exactly which pitches matter.
            var basis = mesh;
            if (!building.get() && basis != null && !touchesMesh(basis, key)
                    && (evicted == Long.MIN_VALUE || !touchesMesh(basis, evicted))
                    && (expired == Long.MIN_VALUE || !touchesMesh(basis, expired))) {
                generation.incrementAndGet();
                return;
            }
            changedTiles.add(key);
            // Expiry of a local projection reveals its authoritative parent again.
            if (evicted != Long.MIN_VALUE) changedTiles.add(evicted);
            if (expired != Long.MIN_VALUE) changedTiles.add(expired);
            if (changedTiles.size() > 192) {
                // A busy flight can overflow every journal before the worker finishes.
                // Finish this coherent snapshot, then rebuild with the newest packets.
                if (reader != null) reader.freeze(observed);
                changedTiles.clear();
                fullRefresh = true;
            }
        }
        dirty = true;
        generation.incrementAndGet();
	}

    boolean touchesMesh(PlanetSurfaceMesh candidate, long key) {
        for (var patch : candidate.patches) if (patch.affected(key)) return true;
        // Landmark bases also consult L0, even if their enclosing ring is coarse.
        if (SectionKey.level(key) == 0 && !landmarks.isEmpty()) {
            int sx = SectionKey.sectionX(key), sz = SectionKey.sectionZ(key);
            for (var mark : landmarks) {
                if (SectionKey.sectionOf(mark.x(),0) == sx && SectionKey.sectionOf(mark.z(),0) == sz)
                    return true;
            }
        }
        return false;
    }

	/**
	 * Observed height at a position, or {@link SurfaceSection#NO_HEIGHT} where nothing was ever
	 * seen — which is where the procedural map takes over.
	 */
	public short observedHeight(double worldX, double worldZ, int level) {
		return observed.heightAt((int) Math.floor(worldX), (int) Math.floor(worldZ), level);
	}

	public float observedSurfaceY(double worldX, double worldZ, int level) {
		return observed.surfaceY((int) Math.floor(worldX), (int) Math.floor(worldZ), level);
	}

	public float reliefY(int x, int z) { return observed.reliefY(x, z, 0); }
    /** A continuous altitude reference for the ground fade, clip radius, DH and ring plan.
     * This never fills missing geometry. A coarse maximum is not the height under the eye. */
    double eyeGround(double x, double z, long seed, boolean nativeWorld) {
        return eyeGround(x,z,seed,nativeWorld,null);
    }

    double eyeGround(double x, double z, long seed, boolean nativeWorld, PlanetScale scale) {
        var store = observed;
        var landscape = relief;
        return SurfaceInterpolation.groundHeight(x,z,SectionKey.BASE_CELL,
                (sx,sz,level) -> store.reliefY((int)sx,(int)sz,level),
                (sx,sz) -> groundEstimate((int)sx,(int)sz,seed,nativeWorld,landscape,scale));
    }

    double chartGround(double u,double v,HorizonChart frame) {
        var store=observed;
        return SurfaceInterpolation.height(u,v,SectionKey.BASE_CELL,(x,z) ->
                frame.height(store.peek(frame.key((int)x,(int)z)),(int)x,(int)z));
    }

    /** Height for a readiness query. An unknown native column gives no evidence of residency. */
    double surfaceForCoverage(int x, int z, long seed, boolean nativeWorld) {
        float measured = reliefY(x,z);
        if (measured != SurfaceSection.NO_HEIGHT) return measured;
        var landscape = relief;
        if (nativeWorld && (landscape == null || landscape.elevation(x,z) == SurfaceSection.NO_HEIGHT))
            return Double.NaN;
        return groundEstimate(x,z,seed,nativeWorld,landscape,null);
    }

    /** Reference for the camera and worker LOD plan only. Outside the survey a spherical
     * world's upper surface can be kilometres below the spawn datum. Keep its curvature
     * without materialising any extra terrain or treating an estimate as measured data. */
    static double groundEstimate(int x, int z, long seed, boolean nativeWorld,
                                 EarthRelief landscape, PlanetScale scale) {
        if (landscape != null && (nativeWorld || landscape.flat())) {
            if (landscape.canRefine()) {
                float elevation = landscape.coastElevation(x,z);
                if (elevation != SurfaceSection.NO_HEIGHT)
                    return landscape.surfaceY(x,z,elevation);
            } else {
                short h = landscape.height(x,z);
                if (h != SurfaceSection.NO_HEIGHT)
                    return landscape.flat() || landscape.spherical() ? h : Math.max(PlanetMap.SEA_LEVEL,h);
            }
        }
        if (!nativeWorld) return Math.max(PlanetMap.SEA_LEVEL,PlanetMap.height(seed,x,z));
        if (scale == null) return PlanetMap.SEA_LEVEL;
        double r = scale.earthRadius(), horizontal2 = (double)x*x + (double)z*z;
        double elevation = -PlanetCoast.SEA_DEPTH;
        if (landscape != null && horizontal2 < r*r) {
            var salt = landscape.coastSalt(scale);
            if (salt.isPresent()) {
                double y = scale.earthCenterY() + Math.sqrt(r*r - horizontal2);
                float coast = (float)PlanetCoast.height(scale,x,y,z,0,salt.getAsLong());
                elevation = Math.max(elevation, Math.floor(coast));
            }
        }
        double surface = r + elevation;
        return scale.earthCenterY() + Math.sqrt(Math.max(0,surface*surface - horizontal2));
    }

	public long observedRelief(int x, int z) { return observed.relief(x, z, 0); }

	public PendingImpactMap pendingImpacts() { return pending; }

	public int earthColour(int x, int z) {
		return pending.tint(x, z, 0, observed.colourAt(x, z, 0));
	}

	public int observedColour(double worldX, double worldZ, int level) {
		return observed.colourAt((int) Math.floor(worldX), (int) Math.floor(worldZ), level);
	}

    /** New reader for one worker build. The revision/epoch check still governs publication. */
    MeshSurfaceReader readForMesh() { return readForMesh(false); }
    MeshSurfaceReader readForMesh(boolean includeRelief) { return readForMesh(includeRelief,null); }
    private synchronized MeshSurfaceReader readForMesh(boolean includeRelief, PlanetScale scale) {
        return new MeshSurfaceReader(observed::peek, (includeRelief || relief != null && relief.flat()) ? relief : null,
                recent.snapshot(), scale, scale == null ? null : chart);
    }

	/** Ignore unrelated edits, orbital catalogue packets and coarser tiles when sampling Earth. */
	public synchronized long earthRevision() {
		return earthRevision;
	}

	/** Bracket an asynchronous read of multiple cells to catch concurrent observation updates. */
	public synchronized int observationRevision() {
		return generation.get();
	}

	/** Which stored level has cells closest to the size the horizon is drawing. */
	public static int levelForCell(int cellBlocks) {
		int level = 0;
		while (level < SectionKey.MAX_LEVEL && SectionKey.cellSize(level + 1) <= cellBlocks) level++;
		return level;
	}

	public synchronized void clear() {
        chart = null;
        worldEpoch.incrementAndGet();
		hasSeed = false;
		coast = null;
		relief = null;
		earthRevision++;
		seed = 0L;
		pending = PendingImpactMap.EMPTY;
		scars.clear();
		landmarks = List.of();
        landmarkMembership=Set.of();
		survey.clear();
		recent.clear();
		observed = new StreamedObservations();
		// The one case where the field really does go: the world it described is gone.
		mesh = null;
		invalidate();
	}

	public boolean hasSeed() {
		return hasSeed;
	}

	public Set<HorizonLandmark> landmarksSnapshot() { return landmarkMembership; }

	public long seed() {
		return seed;
	}

	/**
	 * The field around this eye — whatever is built right now, and never a wait.
	 *
	 * <p>This used to build the field inside the call, on the render thread, in the frame that asked
	 * for it. Measured on a live flight: fourteen rebuilds in a session, worst 26ms, which at sixty
	 * frames a second is a dropped frame every time the eye moves far enough. Rebuilds fire every 64
	 * blocks flown, so at this project's speeds that is several a second.
	 *
	 * <p>Now the caller gets the field that exists and the new one is built on {@code drmd-horizon}.
	 * The shape of this is taken from the streaming engine read in PHASE 0 — see
	 * {@code docs/source-audit/algorithm-map.md}: the thread that asks is never the thread that
	 * builds, and it is answered immediately with the best thing available rather than blocked until
	 * the right one exists.
	 *
	 * <p><b>Returns null before the first field exists.</b> That is the honest answer for the first
	 * frames of a world and callers must handle it; the alternative — building the first one inline —
	 * would put the whole 26ms back into exactly the frame where the game is already busiest.
	 */
	public PlanetSurfaceMesh mesh(double camX, double eyeY, double camZ, double inner, double reach,
								   boolean observedOnly) {
        return mesh(camX,eyeY,camZ,inner,reach,observedOnly,null);
    }

    PlanetSurfaceMesh mesh(double camX, double eyeY, double camZ, double inner, double reach,
                           boolean observedOnly, PlanetScale scale) {
        return mesh(camX,eyeY,camZ,inner,reach,observedOnly,scale,null);
    }

    PlanetSurfaceMesh mesh(double camX, double eyeY, double camZ, double inner, double reach,
                           boolean observedOnly, PlanetScale scale, HorizonChart frame) {
        if (!java.util.Objects.equals(chart,frame)) switchChart(frame);
		PlanetSurfaceMesh current = mesh;
		if (current != null && current.observedOnly != observedOnly) current = null;
		// Apply backpressure until the frame finishes accepting this field. Otherwise
        // packets arriving during a slow upload would restart it from page zero forever.
        if (current != null && HorizonVertexBuffer.uploading(current)) return current;
        if (current == null || dirty || current.stale(camX, eyeY, camZ, inner, reach)) {
			requestBuild(camX, eyeY, camZ, inner, reach, observedOnly, scale);
		}
		return current;
	}

    private synchronized void switchChart(HorizonChart frame) {
        // Vertices are in the previous basis. Retire in-flight jobs as well as
        // the visible VBO before a camera close to a seam crosses into a new face.
        chart = frame;
        mesh = null;
        worldEpoch.incrementAndGet();
        invalidate();
    }

	/**
	 * Start a build unless one is already running.
	 *
	 * <p>One at a time, not one per request: the eye moves every frame, so queueing a build per frame
	 * would spend the worker on fields that were obsolete before they started. Whichever build is
	 * running was started for a nearby eye, and if it lands stale the next frame simply asks again.
	 */
	private synchronized void requestBuild(double camX, double eyeY, double camZ, double inner, double reach,
										   boolean observedOnly, PlanetScale scale) {
		if (!hasSeed) return;
		if (!building.compareAndSet(false, true)) return;

        int startedWorld = worldEpoch.get();
		long seedNow = seed;
        var last = mesh;
        var base = !fullRefresh && last != null && last.observedOnly == observedOnly &&
                !last.stale(camX, eyeY, camZ, inner, reach) ? last : null;
        long[] edits = base == null ? null : changedTiles.toLongArray();
        // Rotate the journal under the packet lock. Even a second edit to
        // the same key during this build must be recorded for the next pass.
        changedTiles.clear();
        fullRefresh = false;
        var reader = readForMesh(observedOnly,scale);
        activeReader = reader;
        double bx = base == null ? camX : base.originX;
        double by = base == null ? eyeY : base.originY;
        double bz = base == null ? camZ : base.originZ;
		// Snapshot rather than share: both are read on the worker while the network thread may be
		// writing them. scars is a concurrent set, so copyOf sees a consistent-enough view; landmarks
		// is already immutable and only ever replaced wholesale.
        boolean north = chart == null || chart.face() == SurfaceChart.NORTH;
		Set<Long> scarsNow = north ? Set.copyOf(scars) : Set.of();
		List<HorizonLandmark> marksNow = north ? nearestLandmarks(bx, by, bz) : List.of();

		BUILDER.execute(() -> {
			try {
				long startedNanos = System.nanoTime();
				PlanetSurfaceMesh built = PlanetSurfaceMesh.build(
						seedNow, bx, by, bz, inner, reach, scarsNow, marksNow, observedOnly, base, edits, reader);
				recordBuild(built, (System.nanoTime() - startedNanos) / 1_000_000L, camX, eyeY, camZ);

				synchronized(PlanetClientState.this) {
                    if (worldEpoch.get() != startedWorld || !hasSeed || activeReader != reader) return;
                    // Publish a coherent field even under uninterrupted edits. Keep
                    // the journal for the next pass rather than starving the first frame.
                    mesh = built;
                    activeReader = null;
                    if (fullRefresh) return; // journal overflow already set dirty for the next pass
                    var editsDuringBuild = changedTiles.iterator();
                    while (editsDuringBuild.hasNext()) {
                        if (touchesMesh(built, editsDuringBuild.nextLong())) {
                            dirty = true;
                            return;
                        }
                    }
                    changedTiles.clear();
                    dirty = false;
                }
			} catch (Throwable failure) {
                synchronized (PlanetClientState.this) {
                    // The old journal was consumed by the failed build.
                    if (worldEpoch.get() == startedWorld) invalidate();
                }
				// Throwable rather than Exception, and recorded rather than logged: a build that dies
				// silently on a worker thread reads in-game as "the horizon just stopped updating",
				// which is the hardest kind of failure to attribute.
				DiagProblems.record("horizon", "rebuild failed on the worker thread: " + failure);
			} finally {
                synchronized (PlanetClientState.this) {
                    activeReader = null;
                    building.set(false);
                }
			}
		});
	}

	/** Timings and traces for one finished build. Called on the worker, so every field it writes is volatile. */
	private void recordBuild(PlanetSurfaceMesh built, long tookMillis, double camX, double eyeY, double camZ) {
		DiagTrace.count("horizon.rebuild");
		rebuilds++;
		// Counted always, written down only when it is worth reading. A rebuild fires every 64 blocks
		// of flight, which at this project's speeds is several a second: tracing all of them would
		// fill the buffer with routine work and push out the portal and flight events the trace
		// exists for. The first few show the horizon coming alive; after that only the slow ones
		// carry information.
		if (rebuilds <= 3 || tookMillis >= TRACE_REBUILD_MILLIS) {
			DiagTrace.record("horizon", "rebuilt " + built.quads + " quads in " + tookMillis + "ms at "
					+ Math.round(camX) + "," + Math.round(eyeY) + "," + Math.round(camZ));
		}
		lastRebuildMillis = tookMillis;
		if (tookMillis > worstRebuildMillis) worstRebuildMillis = tookMillis;
		// The threshold that used to mean "a dropped frame" now means "slow", because this no longer
		// runs in a frame. Kept because it is still the number that says whether the worker can keep
		// up with the eye, and lowering it would only hide that.
		if (tookMillis >= REBUILD_SLOW_MILLIS) {
			DiagProblems.record("horizon",
					"rebuild took " + tookMillis + "ms for " + built.quads + " quads");
		}
	}

	/**
	 * A rebuild at or over this many milliseconds is worth recording.
	 *
	 * <p>It used to mean "a dropped frame", because the build happened inside one. It now means the
	 * worker is falling behind the eye, which is a milder problem and still the one worth watching.
	 */
	private static final int REBUILD_SLOW_MILLIS = 20;
	/**
	 * A rebuild at or over this many milliseconds earns a line in the trace.
	 *
	 * <p>Lower than the stutter threshold on purpose: half a frame is not yet a problem but is already
	 * the thing to watch, and the trace is where a trend shows up before it becomes a complaint.
	 */
	private static final int TRACE_REBUILD_MILLIS = 8;

	// Written on the worker, read by the diagnostics report on the render thread.
	private volatile int rebuilds;
	private volatile long lastRebuildMillis = -1;
	private volatile long worstRebuildMillis = -1;

	public int rebuilds() { return rebuilds; }
	/** Milliseconds the last rebuild took, or -1 if the field has never been built. */
	public long lastRebuildMillis() { return lastRebuildMillis; }
	public long worstRebuildMillis() { return worstRebuildMillis; }
	/** The field currently built, or null before the first one — for diagnostics only. */
	public PlanetSurfaceMesh currentMesh() { return mesh; }
	/** Whether a rebuild is running right now — the row that explains a field lagging the eye. */
	public boolean building() { return building.get(); }

	/**
	 * Landmarks by distance from the eye.
	 *
	 * <p>Sorted here rather than in the builder so the budget spends itself on the ones a pilot can
	 * actually pick out: past a certain range two towers are the same two pixels.
	 */
	private List<HorizonLandmark> nearestLandmarks(double camX, double eyeY, double camZ) {
		if (landmarks.isEmpty()) return List.of();
		List<HorizonLandmark> sorted = new ArrayList<>(landmarks);
		sorted.sort((a, b) -> Double.compare(distanceSq(a, camX, eyeY, camZ), distanceSq(b, camX, eyeY, camZ)));
		return sorted;
	}

	private static double distanceSq(HorizonLandmark mark, double camX, double eyeY, double camZ) {
		double dx = mark.x() - camX;
		double dz = mark.z() - camZ;
		double dy=HorizonOrbitalProxy.authored(mark.kind())?mark.y()-eyeY:0;
        return dx * dx + dy * dy + dz * dz;
	}
}
