package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.DescentMod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sections as files under the world folder, one file each.
 *
 * <p>Not the compact region format the plan eventually wants, and deliberately so for a first
 * backend: a file per section has no index to corrupt, no torn tail to recover from and no
 * compaction pass to get wrong, which matters more right now than the bytes it wastes. A section is
 * six kilobytes before compression and under one after it, so a thoroughly explored world costs tens
 * of megabytes. When that stops being acceptable, a region-packed backend is one more implementation
 * of {@link SectionStorage} and nothing above it changes — which is the whole reason the interface
 * is five methods wide.
 *
 * <p>Writes coalesce by key until a budgeted {@link #flushStep} or explicit {@link #flush()}.
 */
public final class FileSectionStorage implements SectionStorage {
	private final Path root;
	private final Map<Long, byte[]> pending = new ConcurrentHashMap<>();
	private final LinkedHashSet<Long> ready = new LinkedHashSet<>();

	public FileSectionStorage(Path root) {
		this.root = root;
	}

	/**
	 * Named by decoded coordinates rather than by the packed key, so a change to the packing does not
	 * orphan what is already on disk.
	 *
	 * <p>A volume section carries its Y in the name and a column does not, which keeps every column
	 * file exactly where it was and stops a volume section at Y=0 landing on the column above it.
	 */
	private Path pathOf(long key) {
		Path dir = root.resolve("L" + SectionKey.level(key));
		if (SectionKey.isColumn(key)) {
			return dir.resolve(SectionKey.sectionX(key) + "_" + SectionKey.sectionZ(key) + ".bin");
		}
		return dir.resolve(SectionKey.sectionX(key) + "_" + SectionKey.sectionY(key) + "_"
				+ SectionKey.sectionZ(key) + ".bin");
	}

	@Override
	public byte[] read(long key) {
		byte[] queued = pending.get(key);
		if (queued != null) return queued.length == 0 ? null : queued;
		Path path = pathOf(key);
		try {
			if (!Files.exists(path)) return null;
			return Files.readAllBytes(path);
		} catch (IOException e) {
			DescentMod.LOGGER.warn("Section {} unreadable: {}", SectionKey.describe(key), e.toString());
			return null;
		}
	}

	@Override
	public void write(long key, byte[] data) {
		synchronized (ready) {
			pending.put(key, data);
			ready.add(key);
		}
	}

	@Override
	public void delete(long key) {
		// An empty array is the tombstone: it has to survive in the map until flush, or a delete
		// followed by a read would still find the file that flush has not removed yet.
		write(key, new byte[0]);
	}

	@Override
	public void flush() {
		flushStep(Integer.MAX_VALUE, true);
	}

	@Override
	public synchronized void flushStep(int budget, boolean checkpoint) {
		if (budget <= 0 || pending.isEmpty()) return;
		int count;
		synchronized (ready) {
			// A failed path keeps its bytes readable. Retry it at the next checkpoint
			// or when replaced, without starving other files or logging every tick.
			if (checkpoint && ready.size() < pending.size()) ready.addAll(pending.keySet());
			count = Math.min(budget, ready.size());
		}
		for (int i = 0; i < count; i++) {
			long key;
			byte[] data;
			synchronized (ready) {
				key = ready.removeFirst();
				data = pending.get(key);
			}
			Path path = pathOf(key);
			try {
				if (data.length == 0) {
					Files.deleteIfExists(path);
				} else {
					Files.createDirectories(path.getParent());
					Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
					Files.write(tmp, data);
					Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
				synchronized (ready) {
					// A newer write, even of the same byte array, owns a new slot.
					if (!ready.contains(key)) pending.remove(key, data);
				}
			} catch (IOException e) {
				// Keep it pending: the next flush tries again rather than losing the observation.
				DescentMod.LOGGER.warn("Section {} not written: {}", SectionKey.describe(key), e.toString());
			}
		}
	}

	@Override
	public void close() {
		flush();
	}

	public int pendingCount() {
		return pending.size();
	}
}
