package com.terminaldetector.drmd.world.store;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The observed world, at every level of detail: what has been seen, where, and what colour it was.
 *
 * <p>Sits between a {@link SectionStorage} and everything that wants to know what the ground looks
 * like beyond the chunks it holds. Sections are loaded on demand, kept while they are being used and
 * written back when they are evicted or the world saves.
 *
 * <p>Coarser levels are <em>rebuilt</em> from their children rather than accumulated into. Folding
 * each observation upward as it arrives would be cheaper by an order, and wrong the moment the world
 * gets shorter — a mountain dug away, a tower shot down — because a running maximum has no way to
 * come back down. Only quadrants with changed children need folding into the previous snapshot.
 * A missing sibling does not invalidate surveyed terrain.
 *
 * <p>The rebuild climbs one level per pass: a section that has just been rebuilt marks its own
 * parent, and so on up. That ordering is not decoration — see the note on {@link #set}.
 */
public final class SurfaceStore {
	/** Sections kept resident before the coldest are written back and dropped. */
	private static final int RESIDENT_CAP = 512;

	private final SectionStorage storage;
	private final Map<Long, SurfaceSection> live = new ConcurrentHashMap<>();
	private final Deque<Long> residency = new ArrayDeque<>();
	// Server thread only. Repeated edits merge in place without starving older regions.
	private final java.util.LinkedHashMap<Long, Integer> dirtyParents = new java.util.LinkedHashMap<>();
	// At most RESIDENT_CAP keys. Resolve the current snapshot only when its turn comes.
	private final Deque<Long> saving = new ArrayDeque<>();
	// Server thread. Count queued folds beneath each ancestor, including itself.
	// New subscribers must not receive an old parent after an edited child while
	// the budgeted rebuild is still climbing up the tree.
	private final Map<Long, Integer> pendingFolds = new java.util.HashMap<>();

	boolean pending(long key) { return !pendingFolds.isEmpty() && pendingFolds.containsKey(key); }

	private void accountFold(long key, int delta) {
		while (true) {
			if (pendingFolds.merge(key, delta, Integer::sum) == 0) pendingFolds.remove(key);
			long next = SectionKey.parent(key);
			if (next == key) return;
			key = next;
		}
	}

	public SurfaceStore(SectionStorage storage) {
		this.storage = storage;
	}

	/** The section for a key, loaded or created. */
	public SurfaceSection section(long key) {
		SurfaceSection existing = live.get(key);
		if (existing != null) return existing;
		SurfaceSection loaded = load(key);
		if (loaded == null) loaded = new SurfaceSection();
		SurfaceSection raced = live.putIfAbsent(key, loaded);
		if (raced != null) return raced;
		synchronized (residency) {
			residency.addLast(key);
		}
		evictIfCrowded();
		return loaded;
	}

	/** Metadata-only fast path for the server streamer. Never starts a storage read. */
	SurfaceSection resident(long key) { return live.get(key); }

    /** A chart is already a complete snapshot merged with the async disk read.
     * Its shader builds the two colour mips. It must never feed the XZ hierarchy. */
    void publishChart(long key, SurfaceSection section) {
        if (SurfaceChart.tag(key) == 0) throw new IllegalArgumentException("Not a surface chart");
        install(key, section, false);
    }

	/** The section for a key only if something is known there — never creates one. */
	public SurfaceSection peek(long key) {
		SurfaceSection existing = live.get(key);
		if (existing != null) return existing;
		SurfaceSection loaded = load(key);
		if (loaded == null) return null;
		SurfaceSection raced = live.putIfAbsent(key, loaded);
		if (raced != null) return raced;
		synchronized (residency) {
			residency.addLast(key);
		}
		evictIfCrowded();
		return loaded;
	}

	// An isolated storage read also used by the stream worker. Never publish
	// into live or evict dirty server sections from a background thread.
	SurfaceSection load(long key) {
		byte[] bytes = storage.read(key);
		return bytes == null ? null : SurfaceSection.fromBytes(bytes);
	}

	/**
	 * Record what is on top at a world position, replacing what was there.
	 *
	 * <p>Only level 0 is written. The levels above it are marked for rebuild and done in
	 * {@link #rebuildDirty}, on a budget, off the path of whatever is ingesting.
	 */
	public boolean set(int blockX, int blockZ, int worldHeight, int rgb) {
		return set(blockX, blockZ, worldHeight, rgb, 0);
	}

	boolean set(int blockX, int blockZ, int worldHeight, int rgb, int drop) {
		return set(blockX, blockZ, worldHeight, rgb, drop, 0);
	}

	boolean set(int blockX, int blockZ, int worldHeight, int rgb, int drop, long detail) {
		long key = SectionKey.of(0, SectionKey.sectionOf(blockX, 0), SectionKey.sectionOf(blockZ, 0));
		boolean changed = section(key).set(
				SectionKey.cellInSection(blockX, 0), SectionKey.cellInSection(blockZ, 0),
				worldHeight, rgb, drop, detail);
		// Only the immediate parent. Rebuilding it marks *its* parent, so the change climbs the
		// levels one pass at a time. Marking the whole chain at once looks equivalent and is not:
		// the dirty set has no order, so level 2 could be rebuilt before level 1 exists, find no
		// children, quietly build nothing — and it is out of the set by then, so nothing ever
		// fixes it. That leaves the coarse rings of the horizon permanently empty.
		if (changed) markParent(key);
		return changed;
	}

	/** Editing below the previous winning block cannot have lowered its top face.
	 * An unloaded replacement is unknown, never a zero-height measurement. */
	boolean forgetAffectedPeak(int blockX, int blockZ, int highestChangedY) {
		short old = heightAt(blockX, blockZ, 0);
		if (old == SurfaceSection.NO_HEIGHT) return false;
		if (highestChangedY >= old - 1) return forget(blockX, blockZ);
		// A change to the bed beneath the rim can invalidate the shallow survey
		// without moving the peak. Withdraw just the detail until remeasurement.
		if (highestChangedY < old - 4 || relief(blockX, blockZ, 0) == 0) return false;
		int drop = Math.round((old - surfaceY(blockX, blockZ, 0)) * 4);
		return set(blockX, blockZ, old, colourAt(blockX, blockZ, 0), drop, 0);
	}

	boolean forget(int blockX, int blockZ) {
		long key = SectionKey.of(0, SectionKey.sectionOf(blockX, 0), SectionKey.sectionOf(blockZ, 0));
		var current = peek(key);
		if (current == null || !current.forget(SectionKey.cellInSection(blockX, 0), SectionKey.cellInSection(blockZ, 0))) return false;
		markParent(key);
		return true;
	}

	private void markParent(long key) {
		long parent = SectionKey.parent(key);
		if (parent == key) return;
		int bit = quadrant(SectionKey.sectionX(key) & 1, SectionKey.sectionZ(key) & 1);
		Integer existing = dirtyParents.putIfAbsent(parent, bit);
		if (existing == null) accountFold(parent, 1);
		else if ((existing & bit) == 0) dirtyParents.put(parent, existing | bit);
	}

	private static int quadrant(int x, int z) {
		return 1 << (x + 2 * z);
	}

	/** Top height at a position and level, or {@link SurfaceSection#NO_HEIGHT} if never seen. */
	public short heightAt(int blockX, int blockZ, int level) {
		SurfaceSection s = peek(SectionKey.of(level,
				SectionKey.sectionOf(blockX, level), SectionKey.sectionOf(blockZ, level)));
		if (s == null) return SurfaceSection.NO_HEIGHT;
		return s.height(SectionKey.cellInSection(blockX, level), SectionKey.cellInSection(blockZ, level));
	}

	/** Effective top face, including sub-block losses, in blocks. */
	public float surfaceY(int blockX, int blockZ, int level) {
		SurfaceSection s = peek(SectionKey.of(level,
				SectionKey.sectionOf(blockX, level), SectionKey.sectionOf(blockZ, level)));
		if (s == null) return SurfaceSection.NO_HEIGHT;
		return s.surfaceY(SectionKey.cellInSection(blockX, level), SectionKey.cellInSection(blockZ, level));
	}

	public long relief(int blockX, int blockZ, int level) {
		var section = peek(SectionKey.of(level, SectionKey.sectionOf(blockX, level), SectionKey.sectionOf(blockZ, level)));
		return section == null ? 0 : section.relief(SectionKey.cellInSection(blockX, level), SectionKey.cellInSection(blockZ, level));
	}

	public float reliefY(int blockX, int blockZ, int level) {
		var section = peek(SectionKey.of(level, SectionKey.sectionOf(blockX, level), SectionKey.sectionOf(blockZ, level)));
		return section == null ? SurfaceSection.NO_HEIGHT :
				section.reliefY(SectionKey.cellInSection(blockX, level), SectionKey.cellInSection(blockZ, level));
	}

	/** Colour at a position and level. Only meaningful where {@link #heightAt} is known. */
	public int colourAt(int blockX, int blockZ, int level) {
		SurfaceSection s = peek(SectionKey.of(level,
				SectionKey.sectionOf(blockX, level), SectionKey.sectionOf(blockZ, level)));
		if (s == null) return 0;
		return s.colour(SectionKey.cellInSection(blockX, level), SectionKey.cellInSection(blockZ, level));
	}

	/**
	 * Rebuild up to {@code budget} coarse sections whose children have changed.
	 *
	 * <p>Changed children replace their quadrants, so a parent can get shorter as well as taller.
	 */
	public int rebuildDirty(int budget) {
		return rebuildDirty(budget,key -> {});
	}

	/** Publish a parent only after its new data is installed and available to the streamer. */
	public int rebuildDirty(int budget, java.util.function.LongConsumer published) {
		int done = 0;
		int count = Math.min(budget, dirtyParents.size());
		while (done < count) {
			var entry = dirtyParents.pollFirstEntry();
			long key = entry.getKey();
			boolean changed = rebuild(key, entry.getValue());
			accountFold(key, -1);
			if (changed) published.accept(key);
			done++;
		}
		return done;
	}

	private boolean rebuild(long key, int changes) {
		int level = SectionKey.level(key);
		if (level <= 0) return false;
		var previous = peek(key);
		// If the parent itself was lost, rebuild all available siblings to restore coverage.
		SurfaceSection parent = previous == null ? new SurfaceSection() : new SurfaceSection(previous);
		for (int qx = 0; qx < 2; qx++) {
			for (int qz = 0; qz < 2; qz++) {
				if (previous != null && (changes & quadrant(qx, qz)) == 0) continue;
				long childKey = SectionKey.of(level - 1,
						SectionKey.sectionX(key) * 2 + qx, SectionKey.sectionZ(key) * 2 + qz);
				SurfaceSection child = peek(childKey);
				if (child == null) continue;
				parent.mipFrom(child, qx, qz);
			}
		}
		if (!parent.isDirty()) return false;
		// A newly folded parent is already visible to the streamer. Keep it dirty,
		// just like level zero, instead of deflating every intermediate version.
		install(key, parent, false);
		markParent(key);
		return true;
	}

	private void evictIfCrowded() {
		while (live.size() > RESIDENT_CAP) {
			Long oldest;
			synchronized (residency) {
				oldest = residency.pollFirst();
			}
			if (oldest == null) return;
			SurfaceSection section = live.remove(oldest);
			if (section != null && section.isDirty()) store(oldest, section);
		}
	}

	private void store(long key, SurfaceSection section) {
		storage.write(key, section.toBytes());
		section.clean();
	}

	/**
	 * Install a section built elsewhere.
	 *
	 * <p>What the client does with everything the server sends it: the section is already whole, so
	 * there is nothing to merge and nothing to rebuild from — it simply replaces what was there.
	 */
	public void put(long key, SurfaceSection section) {
		// Network delivery must still advance the client's backing packet window.
		install(key, section, true);
	}

	private void install(long key, SurfaceSection section, boolean writeThrough) {
		SurfaceSection previous = live.put(key, section);
		if (previous == null) {
			synchronized (residency) {
				residency.addLast(key);
			}
		}
		if (writeThrough) store(key, section);
		evictIfCrowded();
	}

	/** Drop everything, resident and stored. */
	public void reset() {
		live.clear();
		dirtyParents.clear();
		pendingFolds.clear();
		saving.clear();
		synchronized (residency) {
			residency.clear();
		}
	}

	/** Periodic server save. Spread both compression and file replacement over ticks.
	 * Evictions already stage their own bytes. A key replaced while waiting is
	 * resolved from live, so this queue can never publish an older snapshot. */
	void saveStep(int budget, boolean checkpoint) {
		if (budget <= 0) return;
		if (checkpoint && saving.isEmpty()) {
			live.forEach((key, section) -> {
				if (section.isDirty()) saving.addLast(key);
			});
		}
		for (int n = 0; n < budget && !saving.isEmpty(); n++) {
			long key = saving.removeFirst();
			SurfaceSection section = live.get(key);
			if (section != null && section.isDirty()) store(key, section);
		}
		storage.flushStep(budget, checkpoint);
	}

	/** Explicit save and shutdown still complete synchronously. */
	public void flush() {
		saving.clear();
		for (Map.Entry<Long, SurfaceSection> entry : live.entrySet()) {
			if (entry.getValue().isDirty()) store(entry.getKey(), entry.getValue());
		}
		storage.flush();
	}

	public void close() {
		// Resuming a save must not resurrect a distant tower demolished on the last tick.
		while (!dirtyParents.isEmpty()) rebuildDirty(Integer.MAX_VALUE);
		flush();
		storage.close();
		live.clear();
		dirtyParents.clear();
		pendingFolds.clear();
		saving.clear();
		synchronized (residency) {
			residency.clear();
		}
	}

	public int residentCount() {
		return live.size();
	}

	public int dirtyParentCount() {
		return dirtyParents.size();
	}

	/** Keys of everything resident and known — what a streamer would consider sending. */
	public Set<Long> residentKeys() {
		return new HashSet<>(live.keySet());
	}
}
