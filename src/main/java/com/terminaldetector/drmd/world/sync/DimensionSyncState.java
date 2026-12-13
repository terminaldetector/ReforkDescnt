package com.terminaldetector.drmd.world.sync;

import com.terminaldetector.drmd.world.dungeon.MeteorLanding;
import java.util.ArrayDeque;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Cross-dimension persistent sync state — lives on the Overworld, shared by End/orbit/column.
 * Facilities, meteor falls, and last detonation stamp survive restarts.
 */
public class DimensionSyncState extends PersistentState {
	public static final String ID = "drmd_dimension_sync";

	public static final class FacilityNbt {
		public UUID id;
		public BlockPos core;
		public String vitality;
		public boolean orbital;
		public String phase;
		public int ticksLeft;
		public BlockPos exit; // nullable
		public Identifier dim;

		public NbtCompound write() {
			NbtCompound n = new NbtCompound();
			n.putUuid("id", id);
			n.putInt("x", core.getX());
			n.putInt("y", core.getY());
			n.putInt("z", core.getZ());
			n.putString("vit", vitality);
			n.putBoolean("orb", orbital);
			n.putString("phase", phase);
			n.putInt("ticks", ticksLeft);
			if (exit != null) {
				n.putInt("ex", exit.getX());
				n.putInt("ey", exit.getY());
				n.putInt("ez", exit.getZ());
			}
			n.putString("dim", dim.toString());
			return n;
		}

		public static FacilityNbt read(NbtCompound n) {
			FacilityNbt f = new FacilityNbt();
			f.id = n.getUuid("id");
			f.core = new BlockPos(n.getInt("x"), n.getInt("y"), n.getInt("z"));
			f.vitality = n.getString("vit");
			f.orbital = n.getBoolean("orb");
			f.phase = n.getString("phase");
			f.ticksLeft = n.getInt("ticks");
			if (n.contains("ex")) {
				f.exit = new BlockPos(n.getInt("ex"), n.getInt("ey"), n.getInt("ez"));
			}
			f.dim = Identifier.tryParse(n.getString("dim"));
			if (f.dim == null) f.dim = Identifier.of("minecraft", "overworld");
			return f;
		}
	}

	public static final class FallNbt {
		public int x, z, ticks, intensity;

		public NbtCompound write() {
			NbtCompound n = new NbtCompound();
			n.putInt("x", x);
			n.putInt("z", z);
			n.putInt("t", ticks);
			n.putInt("i", intensity);
			return n;
		}

		public static FallNbt read(NbtCompound n) {
			FallNbt f = new FallNbt();
			f.x = n.getInt("x");
			f.z = n.getInt("z");
			f.ticks = n.getInt("t");
			f.intensity = n.getInt("i");
			return f;
		}
	}

	private final List<FacilityNbt> facilities = new ArrayList<>();
	private final List<FallNbt> falls = new ArrayList<>();
    // Expired falls are excluded from the countdown HUD. Keep them in this same save
    // so a save cannot contain both the countdown and its deferred ground edit.
    private final ArrayDeque<MeteorLanding> landings = new ArrayDeque<>();

    private long landingRevision;

    /** Expired impacts only. No countdown copies, tickets or reads of the target column. */
    public long landingRevision() { return landingRevision; }
    public java.util.Collection<MeteorLanding> pendingTargets() {
        return java.util.Collections.unmodifiableCollection(landings);
    }

    public int pendingLandings() { return landings.size(); }

    public void deferLanding(int x, int z, int intensity) {
        landings.addLast(new MeteorLanding(x, z, Math.clamp(intensity, 1, 3)));
        landingRevision++;
        markDirty();
    }

    /** Round robin, at most two availability probes and one resolved footprint per pass. */
    public void resolveLandings(ServerWorld world) {
        if (!world.getServer().isOnThread()) return;
        int limit = Math.min(2, landings.size());
        for (int i = 0; i < limit; i++) {
            var landing = landings.getFirst();
            if (landing.resolve(world)) {
                landings.removeFirst();
                landingRevision++;
                markDirty();
                return;
            }
            landings.addLast(landings.removeFirst());
        }
    }

	private long lastDetonationGameTime = -1;
	private int lastDetonationX, lastDetonationY, lastDetonationZ;
	private boolean lastDetonationOrbital;

    private static final Type<DimensionSyncState> TYPE =
            new Type<>(DimensionSyncState::new, DimensionSyncState::fromNbt, null);

	public static DimensionSyncState get(ServerWorld overworld) {
		PersistentStateManager mgr = overworld.getPersistentStateManager();
		return mgr.getOrCreate(TYPE, ID);
	}

	public DimensionSyncState() {}

	public static DimensionSyncState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
		DimensionSyncState s = new DimensionSyncState();
		NbtList fac = nbt.getList("facilities", NbtElement.COMPOUND_TYPE);
		for (int i = 0; i < fac.size(); i++) s.facilities.add(FacilityNbt.read(fac.getCompound(i)));
		NbtList fl = nbt.getList("falls", NbtElement.COMPOUND_TYPE);
		for (int i = 0; i < fl.size(); i++) s.falls.add(FallNbt.read(fl.getCompound(i)));
        var pending = nbt.getIntArray("groundFalls");
        for (int i = 0; i + 2 < pending.length; i += 3) {
            if (pending[i + 2] >= 1 && pending[i + 2] <= 3)
                s.landings.addLast(new MeteorLanding(pending[i], pending[i + 1], pending[i + 2]));
        }
		if (nbt.contains("lastDet")) {
			NbtCompound d = nbt.getCompound("lastDet");
			s.lastDetonationGameTime = d.getLong("t");
			s.lastDetonationX = d.getInt("x");
			s.lastDetonationY = d.getInt("y");
			s.lastDetonationZ = d.getInt("z");
			s.lastDetonationOrbital = d.getBoolean("orb");
		}
		return s;
	}

	@Override
	public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		NbtList fac = new NbtList();
		for (FacilityNbt f : facilities) fac.add(f.write());
		nbt.put("facilities", fac);
		NbtList fl = new NbtList();
		for (FallNbt f : falls) fl.add(f.write());
		nbt.put("falls", fl);
        int[] pending = new int[landings.size() * 3];
        int index = 0;
        for (var landing : landings) {
            pending[index++] = landing.x();
            pending[index++] = landing.z();
            pending[index++] = landing.intensity();
        }
        nbt.putIntArray("groundFalls", pending);
		if (lastDetonationGameTime >= 0) {
			NbtCompound d = new NbtCompound();
			d.putLong("t", lastDetonationGameTime);
			d.putInt("x", lastDetonationX);
			d.putInt("y", lastDetonationY);
			d.putInt("z", lastDetonationZ);
			d.putBoolean("orb", lastDetonationOrbital);
			nbt.put("lastDet", d);
		}
		return nbt;
	}

	public List<FacilityNbt> facilities() { return facilities; }
	public List<FallNbt> falls() { return falls; }

	public void replaceFacilities(List<FacilityNbt> next) {
        if (facilities.size() == next.size()) {
            boolean changed = false;
            for (int i = 0; i < next.size() && !changed; i++) {
                FacilityNbt a = facilities.get(i), b = next.get(i);
                changed = a.ticksLeft != b.ticksLeft || a.orbital != b.orbital
                        || !a.id.equals(b.id) || !a.core.equals(b.core) || !a.dim.equals(b.dim)
                        || !a.phase.equals(b.phase) || !a.vitality.equals(b.vitality)
                        || !java.util.Objects.equals(a.exit, b.exit);
            }
            if (!changed) return;
        }
		facilities.clear();
		facilities.addAll(next);
		markDirty();
	}

	public void replaceFalls(List<FallNbt> next) {
        if (falls.size() == next.size()) {
            boolean changed = false;
            for (int i = 0; i < next.size() && !changed; i++) {
                FallNbt a = falls.get(i), b = next.get(i);
                changed = a.x != b.x || a.z != b.z || a.ticks != b.ticks || a.intensity != b.intensity;
            }
            if (!changed) return;
        }
		falls.clear();
		falls.addAll(next);
		markDirty();
	}

	public void recordDetonation(long gameTime, BlockPos at, boolean orbital) {
		lastDetonationGameTime = gameTime;
		lastDetonationX = at.getX();
		lastDetonationY = at.getY();
		lastDetonationZ = at.getZ();
		lastDetonationOrbital = orbital;
		markDirty();
	}

	public long lastDetonationGameTime() { return lastDetonationGameTime; }
	public BlockPos lastDetonationPos() {
		return lastDetonationGameTime < 0 ? null
				: new BlockPos(lastDetonationX, lastDetonationY, lastDetonationZ);
	}
	public boolean lastDetonationOrbital() { return lastDetonationOrbital; }
}
