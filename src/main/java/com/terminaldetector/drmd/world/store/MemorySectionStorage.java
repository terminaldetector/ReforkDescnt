package com.terminaldetector.drmd.world.store;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory storage. The network client uses the same packet window as the sender. */
public final class MemorySectionStorage implements SectionStorage {
	// At most 512 streamed sections and the 16 fixed Earth tiles. Even at the largest
	// detail encoding (15,617 bytes), section payloads stay below 8 MiB per client.
	static final int STREAM_CAPACITY = 512;

	/** One writer per connection. Reads by mesh workers never change delivery order. */
	public static final class PacketWindow {
		private final LinkedHashSet<Long> order = new LinkedHashSet<>();

		public Long received(long key) {
			if (EarthSurfaceWindow.contains(key)) return null;
			order.addLast(key);
			return order.size() > STREAM_CAPACITY ? order.removeFirst() : null;
		}
	}

	private final Map<Long, byte[]> sections = new ConcurrentHashMap<>();
	private final PacketWindow window;

	/** Lossless backing for non-network stores, which have no source for retransmission. */
	public MemorySectionStorage() {
		this(null);
	}

	private MemorySectionStorage(PacketWindow window) {
		this.window = window;
	}

	public static MemorySectionStorage streamed() {
		return new MemorySectionStorage(new PacketWindow());
	}

	@Override
	public byte[] read(long key) {
		return sections.get(key);
	}

	@Override
	public synchronized void write(long key, byte[] data) {
		if (window != null) {
			Long evicted = window.received(key);
			if (evicted != null) sections.remove(evicted);
		}
		sections.put(key, data);
	}

	@Override
	public synchronized void delete(long key) {
		if (window != null) window.order.remove(key);
		sections.remove(key);
	}

	@Override
	public void flush() {
		// Nothing behind this one.
	}

	@Override
	public synchronized void close() {
		if (window != null) window.order.clear();
		sections.clear();
	}

	public int size() {
		return sections.size();
	}
}
