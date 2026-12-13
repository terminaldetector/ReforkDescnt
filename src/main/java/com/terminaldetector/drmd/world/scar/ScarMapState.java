package com.terminaldetector.drmd.world.scar;

import com.terminaldetector.drmd.world.dungeon.MeteorLanding;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateManager;

import java.util.LinkedHashSet;

/**
 * Where reactor detonations burned the planet, in 32-block cells on the Overworld.
 *
 * <p>A marker is permanent history. Only a new, explicitly pending marker can
 * modify the ground. Historical saves lack a completion marker, so migrating
 * them must never cut through a player's repairs.
 *
 * <p>The state ID and NBT shape are inherited rather than fresh, so a world saved by an earlier
 * build keeps the scars it already has. Cells that were merely explored are dropped on read.
 */
public class ScarMapState extends PersistentState {
	/** Inherited from the planet map this replaces — existing saves keep their scars. */
	public static final String ID = "drmd_planet_map";

	/** Cell edge in blocks. Two chunks: coarse enough that a crater field stays cheap to store. */
	public static final int CELL = 32;

	/** Soft cap so NBT stays bounded — oldest scars fall off first. */
	public static final int MAX_CELLS = 12_000;

	/** Legacy flag bit for a scarred cell in the planet-map NBT. */
	private static final int F_SCAR = 2;
	/** Legacy flag bits written back so an older build still reads these cells as scars. */
	private static final int F_EXPLORED_SCAR = 3;

	private final LinkedHashSet<Long> scars = new LinkedHashSet<>();
    private final LinkedHashSet<Long> pending = new LinkedHashSet<>();
    private long mapRevision;

    /** Retry rotation is not a visual change. Server thread, current session only. */
    public long mapRevision() { return mapRevision; }
    public java.util.Collection<Long> pendingCells() {
        return java.util.Collections.unmodifiableCollection(pending);
    }

	public static ScarMapState get(ServerWorld overworld) {
		PersistentStateManager mgr = overworld.getPersistentStateManager();
		return mgr.getOrCreate(new Type<>(ScarMapState::new, ScarMapState::fromNbt, null), ID);
	}

	public ScarMapState() {}

	public static ScarMapState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
		ScarMapState s = new ScarMapState();
		NbtList list = nbt.getList("cells", NbtElement.COMPOUND_TYPE);
		for (int i = 0; i < list.size(); i++) {
			NbtCompound c = list.getCompound(i);
			// Absent flags means a cell written by this build, which only ever writes scars.
			if (c.contains("f") && (c.getInt("f") & F_SCAR) == 0) continue;
			long key = key(c.getInt("cx"), c.getInt("cz"));
            if (s.scars.add(key) && c.getBoolean("pending")) s.pending.add(key);
		}
        s.trim();
		return s;
	}

	@Override
	public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		NbtList list = new NbtList();
		for (long key : scars) {
			NbtCompound c = new NbtCompound();
			c.putInt("cx", cx(key));
			c.putInt("cz", cz(key));
			c.putInt("f", F_EXPLORED_SCAR);
            if (pending.contains(key)) c.putBoolean("pending", true);
			list.add(c);
		}
		nbt.put("cells", list);
		return nbt;
	}

	public boolean scarred(int cellX, int cellZ) {
		return scars.contains(key(cellX, cellZ));
	}

    public void scar(int cellX, int cellZ) {
        record(key(cellX, cellZ), true);
    }

    /** An exact landing owns the edit. Its coarse map marker must not cut a second crater. */
    public void recordLanding(int blockX, int blockZ) {
        record(key(cellOf(blockX), cellOf(blockZ)), false);
    }

    private void record(long key, boolean schedule) {
        if (!scars.add(key)) return;
        if (schedule) pending.add(key);
        mapRevision++;
        trim();
        markDirty();
    }

    public int pendingCount() { return pending.size(); }

    public void advance(ServerWorld world) {
        if (pending.isEmpty() || !world.getServer().isOnThread()) return;
        long key = pending.getFirst();
        long x = (long)cx(key) * CELL + CELL / 2;
        long z = (long)cz(key) * CELL + CELL / 2;
        if (Math.abs(x) > 29_999_980 || Math.abs(z) > 29_999_980
                || new MeteorLanding((int)x, (int)z, 2).resolveScar(world)) {
            pending.remove(key);
            mapRevision++;
            markDirty();
        } else {
            pending.addLast(key);
        }
    }

	public void scarBlock(int blockX, int blockZ) {
		scar(cellOf(blockX), cellOf(blockZ));
	}

	public int size() {
		return scars.size();
	}

	/** Cell keys, for the client snapshot. Insertion-ordered, so the oldest scars go first. */
	public java.util.Collection<Long> cells() {
		return java.util.Collections.unmodifiableCollection(scars);
	}

	public static int cellOf(int block) {
		return Math.floorDiv(block, CELL);
	}

	private static long key(int cellX, int cellZ) {
		return ((long) cellX << 32) ^ (cellZ & 0xffffffffL);
	}

	private static int cx(long key) {
		return (int) (key >> 32);
	}

	private static int cz(long key) {
		return (int) key;
	}

	private void trim() {
		while (scars.size() > MAX_CELLS) {
			var it = scars.iterator();
			pending.remove(it.next());
			it.remove();
		}
	}
}
