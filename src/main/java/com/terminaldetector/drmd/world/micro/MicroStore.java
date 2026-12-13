package com.terminaldetector.drmd.world.micro;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which blocks are not whole any more, and how much of each is left.
 *
 * <p>Only damaged blocks have entries. Keep all three signed coordinates in memory and on disk.
 * The width of each field in Minecraft's packed long depends on the active cubic provider.
 *
 * <p>A block that reaches zero leaves the map at the same moment it leaves the world, so this never
 * accumulates the history of everything that has ever been destroyed.
 */
public class MicroStore extends PersistentState {
	public static final String ID = "drmd_microblocks";

	/** Ceiling on tracked blocks, so a runaway explosion cannot grow the save without bound. */
	public static final int MAX_ENTRIES = 262_144;

	private static final String XYZ_MASKS = "masksXYZ";
	private static final int STRIDE = 5; // X, Y, Z, high mask bits, low mask bits
	private final Map<BlockPos, Long> masks = new ConcurrentHashMap<>();

	public static MicroStore get(ServerWorld world) {
		return world.getPersistentStateManager()
				.getOrCreate(new Type<>(MicroStore::new, MicroStore::fromNbt, null), ID);
	}

	public MicroStore() {}

	public static MicroStore fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
		MicroStore s = new MicroStore();
		if (nbt.contains(XYZ_MASKS)) {
			int[] flat = nbt.getIntArray(XYZ_MASKS);
			for (int i = 0; i <= flat.length - STRIDE; i += STRIDE) {
				long mask = ((long) flat[i + 3] << 32) | Integer.toUnsignedLong(flat[i + 4]);
				if (partial(mask)) s.restore(new BlockPos(flat[i], flat[i + 1], flat[i + 2]), mask);
			}
		} else {
			// Sol 28 used the world's own packing (vanilla, TALL or HUGE). No bits
			// identify a different layout or recover an altitude already lost to aliasing.
			long[] flat = nbt.getLongArray("masks");
			for (int i = 0; i <= flat.length - 2; i += 2) {
				if (partial(flat[i + 1])) s.restore(BlockPos.fromLong(flat[i]), flat[i + 1]);
			}
		}
		return s;
	}

	private static boolean partial(long mask) {
		return mask != MicroGrid.FULL && mask != MicroGrid.EMPTY;
	}

	private void restore(BlockPos pos, long mask) {
		if (masks.size() < MAX_ENTRIES || masks.containsKey(pos)) masks.put(pos, mask);
	}

	@Override
	public synchronized NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		int[] flat = new int[masks.size() * STRIDE];
		int i = 0;
		for (var entry : masks.entrySet()) {
			var pos = entry.getKey();
			long mask = entry.getValue();
			flat[i++] = pos.getX();
			flat[i++] = pos.getY();
			flat[i++] = pos.getZ();
			flat[i++] = (int) (mask >>> 32);
			flat[i++] = (int) mask;
		}
		nbt.remove("masks");
		nbt.putIntArray(XYZ_MASKS, flat);
		return nbt;
	}

	/** What is left of the block at a position — {@link MicroGrid#FULL} for anything untouched. */
	public long mask(BlockPos pos) {
		Long stored = masks.get(pos);
		return stored == null ? MicroGrid.FULL : stored;
	}

	public boolean isDamaged(BlockPos pos) {
		return masks.containsKey(pos);
	}

	/**
	 * Record what is left.
	 *
	 * <p>Whole and gone are both absences: a block back to full has nothing to remember, and one at
	 * zero is about to stop existing. Either way the entry goes, which is what keeps the map the
	 * size of the damage rather than the size of the history.
	 */
	public synchronized void set(BlockPos pos, long mask) {
		if (!partial(mask)) {
			clear(pos);
			return;
		}
		if (masks.size() >= MAX_ENTRIES && !masks.containsKey(pos)) return;
		Long previous = masks.put(pos.toImmutable(), mask);
		if (previous == null || previous != mask) markDirty();
	}

	public synchronized void clear(BlockPos pos) {
		if (masks.remove(pos) != null) markDirty();
	}

	public int size() {
		return masks.size();
	}
}
