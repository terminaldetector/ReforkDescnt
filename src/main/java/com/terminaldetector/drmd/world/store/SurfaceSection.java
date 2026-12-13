package com.terminaldetector.drmd.world.store;

/**
 * What the world actually looks like from above, over one section: a top height and a colour for
 * each of 32×32 cells.
 *
 * <p>This is the payload the horizon consumes, so it is what the store holds first. It is a long way
 * short of a voxel section — no overhangs, no interiors, one sample per cell — and that is the
 * point: it is what the current renderer can draw, it costs six kilobytes a section, and it turns
 * the horizon from a plausible planet into the world that was actually flown over. Voxel sections
 * replace it under the same keys when there is something able to draw them.
 *
 * <p>A cell is one chunk at level 0. An empty cell — one nothing has been seen over yet — keeps
 * {@link #NO_HEIGHT}, and the renderer falls back to the procedural map there rather than drawing a
 * hole.
 */
public final class SurfaceSection {
	public static final int CELLS = SectionKey.SECTION_CELLS;
	public static final int AREA = CELLS * CELLS;

	/** Height of a cell nothing has been observed over. */
	public static final short NO_HEIGHT = Short.MIN_VALUE;

	/** Integral tiles retain the original on-disk and network representation. */
	private static final byte FORMAT = 1;
	// Optional two bits per cell give the drop from the integral top in quarters. Keep
	// writing the original format for entire sections with no lowered silhouettes.
	private static final byte QUARTERS = 2;
	private static final byte RELIEF = 3;
	private static final int DETAIL_START = 1 + AREA * 5 + AREA / 4;
	private static final int ENTRY = 10; // unsigned cell index + four unsigned shorts
	private long[] relief;
	private int detailedCells;
	private static final int BYTES = 1 + AREA * 2 + AREA * 3;

	private final short[] height = new short[AREA];
	// Low 24 bits are RGB. Bits 24 and 25 store the drop, avoiding a second resident array.
	private final int[] colour = new int[AREA];
	private boolean dirty;

	public SurfaceSection() {
		java.util.Arrays.fill(height, NO_HEIGHT);
	}

	/** Rebuild changed quadrants without mutating a previously published section. */
	SurfaceSection(SurfaceSection previous) {
		if (previous.relief != null) relief = previous.relief.clone();
		detailedCells = previous.detailedCells;
		System.arraycopy(previous.height, 0, height, 0, AREA);
		System.arraycopy(previous.colour, 0, colour, 0, AREA);
	}

	private static int index(int cellX, int cellZ) {
		return (cellZ & (CELLS - 1)) * CELLS + (cellX & (CELLS - 1));
	}

	public short height(int cellX, int cellZ) {
		return height[index(cellX, cellZ)];
	}

	public int colour(int cellX, int cellZ) {
		return colour[index(cellX, cellZ)] & 0xffffff;
	}

	public float surfaceY(int cellX, int cellZ) {
		int i = index(cellX, cellZ);
		return height[i] - (colour[i] >>> 24) * 0.25f;
	}

	public long relief(int cellX, int cellZ) {
		return relief == null ? 0L : relief[index(cellX, cellZ)];
	}

	public float reliefY(int cellX, int cellZ) {
		return surfaceY(cellX, cellZ) - SurfaceRelief.mean(relief(cellX, cellZ));
	}

	private boolean setRelief(int i, long value) {
		long old = relief == null ? 0L : relief[i];
		if (old == value) return false;
		if (relief == null) relief = new long[AREA];
		if (old == 0) detailedCells++;
		relief[i] = value;
		if (value == 0 && --detailedCells == 0) relief = null;
		return true;
	}

	public boolean known(int cellX, int cellZ) {
		return height[index(cellX, cellZ)] != NO_HEIGHT;
	}

	public boolean isDirty() {
		return dirty;
	}

	public void clean() {
		dirty = false;
	}

	/**
	 * Record what is on top of a cell, replacing whatever was there.
	 *
	 * <p>Unconditional, because a cell is one chunk and one ingest knows the whole answer for it.
	 * A version that kept the taller of old and new could never let the world get shorter.
	 */
	public boolean set(int cellX, int cellZ, int worldHeight, int rgb) {
		return set(cellX, cellZ, worldHeight, rgb, 0);
	}

	boolean set(int cellX, int cellZ, int worldHeight, int rgb, int drop) {
		return set(cellX, cellZ, worldHeight, rgb, drop, 0);
	}

	public boolean set(int cellX, int cellZ, int worldHeight, int rgb, int drop, long detail) {
		if (!SurfaceRelief.valid(detail)) throw new IllegalArgumentException("Invalid relief");
		if (drop < 0 || drop > 3) throw new IllegalArgumentException("Invalid quarter drop");
		int i = index(cellX, cellZ);
		short h = encodeHeight(worldHeight);
		int packed = (drop << 24) | (rgb & 0xffffff);
		if (!setRelief(i, detail) && height[i] == h && colour[i] == packed) return false;
		height[i] = h;
		colour[i] = packed;
		dirty = true;
		return true;
	}

	static short encodeHeight(int worldHeight) {
		return (short) Math.max(Short.MIN_VALUE + 1, Math.min(Short.MAX_VALUE, worldHeight));
	}

	/** Withdraw one invalid observation. The client can use its ordinary unknown-terrain fallback. */
	boolean forget(int cellX, int cellZ) {
		int i = index(cellX, cellZ);
		if (height[i] == NO_HEIGHT) return false;
		setRelief(i, 0);
		height[i] = NO_HEIGHT;
		colour[i] = 0;
		dirty = true;
		return true;
	}

	public boolean sameData(SurfaceSection other) {
		return other != null && java.util.Arrays.equals(height,other.height)
				&& java.util.Arrays.equals(colour,other.colour) && java.util.Arrays.equals(relief, other.relief);
	}

	/** True once anything at all has been seen over this section. */
	public boolean hasAny() {
		for (short h : height) {
			if (h != NO_HEIGHT) return true;
		}
		return false;
	}

	/**
	 * Fold a finer section into this one, into the quadrant it belongs to.
	 *
	 * <p>Four child sections tile a parent, so each contributes a 16×16 corner of it: two child
	 * cells across map to one parent cell, and the tallest of the four wins — a horizon is a
	 * silhouette, and averaging a tower into the field beside it loses the thing it is for. The four
	 * quadrants are disjoint, so this assigns rather than merges, and a parent rebuilt from fresh
	 * can come out shorter than the one before it.
	 */
	public void mipFrom(SurfaceSection child, int quadrantX, int quadrantZ) {
		int offsetX = quadrantX * (CELLS / 2);
		int offsetZ = quadrantZ * (CELLS / 2);
		for (int cx = 0; cx < CELLS / 2; cx++) {
			for (int cz = 0; cz < CELLS / 2; cz++) {
				short best = NO_HEIGHT;
				int bestColour = 0;
				long detail = 0;
				for (int dx = 0; dx < 2; dx++) {
					for (int dz = 0; dz < 2; dz++) {
						int ci = index(cx * 2 + dx, cz * 2 + dz);
						short h = child.height[ci];
						if (h == NO_HEIGHT) continue;
						if (h > best || h == best && (child.colour[ci] >>> 24) < (bestColour >>> 24)) {
							best = h;
							bestColour = child.colour[ci];
							detail = 0;
						}
						if (child.relief != null && h == best && (child.colour[ci] >>> 24) == (bestColour >>> 24))
							detail |= SurfaceRelief.reduce(child.relief[ci], dx + 2 * dz);
					}
				}
				// A present, now-empty child revokes its old peaks. A missing child never calls mipFrom.
				int i = index(offsetX + cx, offsetZ + cz);
				if (!setRelief(i, detail) && height[i] == best && colour[i] == bestColour) continue;
				height[i] = best;
				colour[i] = bestColour;
				dirty = true;
			}
		}
	}

	public byte[] toBytes() {
		int flags = 0;
		for (int c : colour) flags |= c;
		boolean fractional = (flags >>> 24) != 0 || relief != null;
		byte[] out = new byte[fractional ? DETAIL_START + detailedCells * ENTRY : BYTES];
		out[0] = relief != null ? RELIEF : fractional ? QUARTERS : FORMAT;
		int p = 1;
		for (short h : height) {
			out[p++] = (byte) (h >> 8);
			out[p++] = (byte) h;
		}
		for (int c : colour) {
			out[p++] = (byte) (c >> 16);
			out[p++] = (byte) (c >> 8);
			out[p++] = (byte) c;
		}
		if (fractional) {
			for (int i = 0; i < AREA; i++) {
				out[BYTES + (i >> 2)] |= (byte) ((colour[i] >>> 24) << ((i & 3) * 2));
			}
		}
		if (relief != null) {
			p = DETAIL_START;
			for (int i = 0; i < AREA; i++) {
				if (relief[i] == 0) continue;
				out[p++] = (byte) (i >>> 8);
				out[p++] = (byte) i;
				for (int shift = 56; shift >= 0; shift -= 8) out[p++] = (byte) (relief[i] >>> shift);
			}
		}
		return out;
	}

	/** Reads a stored section, or {@code null} for anything this build cannot make sense of. */
	public static SurfaceSection fromBytes(byte[] data) {
		if (data == null || data.length < BYTES) return null;
		boolean detailed = data[0] == RELIEF && data.length > DETAIL_START
				&& data.length <= DETAIL_START + AREA * ENTRY && (data.length - DETAIL_START) % ENTRY == 0;
		boolean fractional = detailed || data[0] == QUARTERS && data.length == DETAIL_START;
		if (!fractional && (data[0] != FORMAT || data.length != BYTES)) return null;
		SurfaceSection s = new SurfaceSection();
		int p = 1;
		for (int i = 0; i < AREA; i++) {
			s.height[i] = (short) (((data[p++] & 0xFF) << 8) | (data[p++] & 0xFF));
		}
		for (int i = 0; i < AREA; i++) {
			s.colour[i] = ((data[p++] & 0xFF) << 16) | ((data[p++] & 0xFF) << 8) | (data[p++] & 0xFF);
		}
		if (fractional) {
			for (int i = 0; i < AREA; i++) {
				int drop = (data[BYTES + (i >> 2)] >>> ((i & 3) * 2)) & 3;
				if (drop != 0 && s.height[i] == NO_HEIGHT) return null;
				s.colour[i] |= drop << 24;
			}
		}
		if (detailed) {
			int last = -1;
			p = DETAIL_START;
			while (p < data.length) {
				int i = (data[p++] & 255) << 8 | (data[p++] & 255);
				if (i <= last || i >= AREA || s.height[i] == NO_HEIGHT) return null;
				long value = 0;
				for (int b = 0; b < 8; b++) value = value << 8 | (data[p++] & 255);
				if (value == 0 || !SurfaceRelief.valid(value)) return null;
				s.setRelief(i, value);
				last = i;
			}
		}
		return s;
	}

	/** Byte size of a legacy, integral section. */
	public static int byteSize() {
		return BYTES;
	}
}
