package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.entity.ModBlockEntities;
import com.terminaldetector.drmd.hyrender.core.CellAddress;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RubblePile;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.store.SurfaceIngest;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.block.BlockState;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.math.BlockPos;

/**
 * What a block that has been shot at is now: the block it used to be, and which of its sixty-four
 * cells survive.
 *
 * <p>The source state is kept rather than a material name, so a carved oak plank is still oak
 * planks — it drops the right thing, sounds right, and can be put back. The mask is one long.
 *
 * <p>Both are sent to clients, because the shape has to be the same on both sides: the server
 * decides what a player can fly through, and a client drawing something else is a wall you bounce
 * off that is not there.
 */
public class CarvedBlockEntity extends BlockEntity {
	private BlockState source = Blocks.STONE.getDefaultState();
	private static final AtomicLong GENERATIONS = new AtomicLong();
    private volatile CellSnapshot geometry = new CellSnapshot(MicroGrid.FULL, 0, 0);
    private final CellAddress address;
    private NbtElement opaqueGeometry;

    public CellSnapshot geometry() { return geometry; }
    public CellAddress address() { return address; }
    public boolean geometryReadOnly() { return opaqueGeometry != null; }
	private boolean organic;
	private boolean authoredRigid;
    // Authored masonry may have exactly the same occupancy. Never use the mask
    // alone to decide whether another fragment can be absorbed.
    private boolean rubble;
	private ThermalDrillCell thermal;
	private net.minecraft.nbt.NbtElement opaqueThermal;
	private com.terminaldetector.drmd.world.geometry.HybridMesh.Neighbourhood shapeKey;
	private net.minecraft.util.shape.VoxelShape cachedOrganicShape;

	public boolean organic() { return organic || thermal!=null&&!thermal.bores().isEmpty(); }
	public boolean naturalSurface() { return organic; }
	public boolean authoredRigid() { return authoredRigid; }
	public ThermalDrillCell thermal(){return thermal;}
	public boolean thermalReadOnly(){return geometryReadOnly() || opaqueThermal!=null;}
	public void setThermal(ThermalDrillCell value){
		setThermal(value, mask());
    }

    void setThermal(ThermalDrillCell value, long remaining) {
        if(thermalReadOnly())throw new IllegalStateException("opaque thermal metadata cannot be replaced");
		if (java.util.Objects.equals(value, thermal) && mask() == remaining) return;
        thermal = value;
        commit(mask() == remaining ? geometry.touch() : geometry.replace(remaining));
		if(world instanceof net.minecraft.server.world.ServerWorld server&&value!=null&&value.heat()>0)
			server.scheduleBlockTick(pos,getCachedState().getBlock(),Math.max(1,(int)Math.min(ThermalDrillCell.COOL_TICKS,value.coolAt()-server.getTime())));
	}

	public boolean authorSurface(boolean smooth) {
		if (thermalReadOnly()) return false;
		if (organic == smooth && authoredRigid == !smooth) return false;
		organic = smooth;
		authoredRigid = !smooth;
		commit(geometry.touch());
		return true;
	}


    private volatile ModelData modelData = ForgeTerrainData.pack(getRenderData());

    @Override
    public ModelData getModelData() { return modelData; }

    private void refreshGeometry() {
        modelData = ForgeTerrainData.pack(getRenderData());
        requestModelDataUpdate();
    }

    public com.terminaldetector.drmd.world.geometry.HybridTerrain.Data getRenderData() {
		return new com.terminaldetector.drmd.world.geometry.HybridTerrain.Data(source, mask(), organic(),
                thermal==null ? java.util.List.of() : thermal.bores(), thermal==null ? 0 : thermal.heat(),
                geometry.revision(), authoredRigid && !organic());
	}

	public net.minecraft.util.shape.VoxelShape organicShape(net.minecraft.world.BlockView view) {
		var key = com.terminaldetector.drmd.world.geometry.HybridTerrain.snapshot(view, pos, getRenderData());
		if (!key.equals(shapeKey)) {
			cachedOrganicShape = com.terminaldetector.drmd.world.geometry.NaturalGeometry.shape(key);
			shapeKey = key;
		}
		return cachedOrganicShape;
	}
	private long cachedMask;
	private java.util.List<MicroGrid.Box> cachedBoxes;

	/** Geometry is rebuilt on damage, not once per block per rendered frame. */
	public java.util.List<MicroGrid.Box> boxes() {
		if (cachedBoxes == null || cachedMask != mask()) {
			cachedMask = mask();
			cachedBoxes = java.util.List.copyOf(MicroGrid.boxes(cachedMask));
		}
		return cachedBoxes;
	}

	public CarvedBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.CARVED, pos, state);
        address = new CellAddress(GENERATIONS.incrementAndGet(), pos.getX(), pos.getY(), pos.getZ());
	}

	public BlockState source() {
		return source;
	}

    public long mask() { return geometry.mask(); }

    /** A body can own only a dry, cold piece with a known source and a single lattice collider. */
    public boolean transferableRigid() {
        return !isRemoved() && authoredRigid && !organic() && !thermalReadOnly() && thermal == null
                && CarvedBlock.rigidMaterial(source) && mask() != MicroGrid.EMPTY && mask() != MicroGrid.FULL
                && getCachedState().getFluidState().isEmpty();
    }

    private boolean currentOwner(ServerWorld server) {
        if (server == null || server != world || !CubicAvailability.onWorldThread(server) || isRemoved()) return false;
        var column = CubicAvailability.fullColumnAt(server,
                com.terminaldetector.drmd.d6.D6ChunkPos.ofBlock(pos.getX(),pos.getY(),pos.getZ()));
        return column != null && column.getBlockEntity(pos) == this;
    }

    /** A proven unsupported wet panel cannot enter a dry hull palette. Leave
     * the fluid in its original cell and spend only the surviving solid mask. */
    public boolean releaseWetRubble(ServerWorld server) {
        if (!currentOwner(server) || server.restoringBlockSnapshots || !authoredRigid || organic()
                || thermalReadOnly() || thermal != null || getCachedState().getFluidState().isEmpty()
                || !CarvedBlock.rigidMaterial(source) || mask()==MicroGrid.EMPTY || mask()==MicroGrid.FULL
                || !com.terminaldetector.drmd.world.edit.WorldEditSafety.permitsNaturalDebris(server,pos)
                || !com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(server,pos,null)) return false;
        var material=source;
        long remaining=mask();
        if (!server.breakBlock(pos,false)) return false;
        if (isRemoved()) MasonryRubble.release(server,pos,material,remaining,net.minecraft.util.math.Vec3d.ofCenter(pos.down()));
        return true;
    }

    /** Quiet exchange during a fragment transfer. The transaction publishes the result or
     * exchanges the same snapshots in reverse. Never roll back over an intervening edit. */
    public boolean exchangeRigid(ServerWorld server, CellSnapshot before, CellSnapshot after) {
        if (after == null || after.mask() == MicroGrid.EMPTY || after.mask() == MicroGrid.FULL
                || !currentOwner(server) || geometry != before || !transferableRigid()) return false;
        // A split can only subtract cells. Its rollback is the inverse, with the same edit receipt.
        var larger = before.revision() < after.revision() ? before : after;
        var smaller = larger == before ? after : before;
        if (larger.lastOperation() != smaller.lastOperation() || smaller.revision() - larger.revision() != 1
                || larger.mask() == smaller.mask() || (smaller.mask() & ~larger.mask()) != 0) return false;
        installGeometry(server, after);
        return true;
    }

    public boolean rubble() { return rubble && transferableRigid() && RubblePile.isPile(mask()); }

    /** Consume only the removed owner captured by the successful player break.
     * A late callback or a second claim cannot redeem the same material twice. */
    boolean claimRemovedRubble(CellSnapshot expected, BlockState material) {
        if (!isRemoved() || !rubble || geometry != expected || source != material
                || !RubblePile.isPile(expected.mask())) return false;
        rubble = false;
        return true;
    }

    /** Called under the body's transfer guard, after placing a fresh rigid carrier. */
    public boolean markRubble(ServerWorld server, CellSnapshot expected) {
        if (!currentOwner(server) || geometry != expected || !transferableRigid() || !RubblePile.isPile(mask()))
            return false;
        rubble = true;
        markDirty();
        return true;
    }

    /** Quiet compare-and-append. No writes to authored cells, stale owners or mixed palettes.
     * The caller retires the incoming body before notifying listeners. */
    public boolean appendRubble(ServerWorld server, CellSnapshot expected, BlockState material, long incoming) {
        if (!currentOwner(server) || geometry != expected || !rubble() || source != material
                || expected.revision() >= Long.MAX_VALUE - 1) return false;
        long combined = RubblePile.combine(expected.mask(), incoming);
        if (combined == 0) return false;
        installGeometry(server, expected.replace(combined));
        return true;
    }

    private void installGeometry(ServerWorld server, CellSnapshot captured) {
        geometry = captured;
        MicroStore.get(server).set(pos, captured.mask());
        refreshGeometry();
        markDirty();
    }

    /** Quiet half of a material transfer. The caller publishes only after all cells have moved. */
    void restoreRigid(ServerWorld server, BlockState material, CellSnapshot captured) {
        rubble = false;
        source = material;
        organic = false;
        authoredRigid = true;
        installGeometry(server, captured);
        com.terminaldetector.drmd.world.contraption.SupportLossQueue.carved(server, pos);
    }

    @Override public void onDataPacket(net.minecraft.network.ClientConnection connection,
                                      BlockEntityUpdateS2CPacket packet, RegistryWrapper.WrapperLookup registries) {
        var before = geometry;
        super.onDataPacket(connection, packet, registries);
        if (world != null && world.isClient && !thermalReadOnly()) CarvedDebris.updated(this, before);
    }

    void init(BlockState source, long mask, boolean organic, boolean authoredRigid) {
        if (geometryReadOnly()) return;
        boolean materialChanged = source != this.source;
        boolean changed = materialChanged || organic != this.organic || authoredRigid != this.authoredRigid;
        this.source = source;
        this.organic = organic;
        this.authoredRigid = authoredRigid;
        var next = geometry.replace(mask);
        if (changed && next == geometry) next = geometry.touch();
        if (next != geometry) commit(next, materialChanged);
    }

    /** Owner-thread bridge for local edits. Full removal belongs to the world's break/drop path. */
    public boolean submit(EditRequest edit) {
        if (!(world instanceof ServerWorld server) || !currentOwner(server) || thermalReadOnly()) return false;
        var next = geometry.submit(edit);
        if (next == geometry || next.mask() == MicroGrid.EMPTY) return false;
        commit(next);
        return true;
    }

    /** A worker may return only a request based on the exact snapshot it received. */
    public boolean submit(CellAddress owner, CellSnapshot captured, EditRequest edit) {
        return owner.accepts(captured, address, geometry) && submit(edit);
    }

    public void setMask(long mask) {
        if (mask == mask() || mask == MicroGrid.EMPTY || thermalReadOnly()) return;
        commit(geometry.replace(mask));
    }

    private void commit(CellSnapshot next) {
        commit(next, false);
    }

    // DH encodes the carrier's resolved material and occupancy. A temperature
    // update can change the near mesh without changing either of these inputs.
    private void commit(CellSnapshot next, boolean materialChanged) {
        boolean occupancyChanged = geometry.mask() != next.mask();
        rubble = false;
        geometry = next;
        markDirty();
        refreshGeometry();
        if (world instanceof ServerWorld server) {
            if (occupancyChanged) MicroStore.get(server).set(pos, next.mask());
            com.terminaldetector.drmd.world.contraption.SupportLossQueue.carved(server, pos);
            if (occupancyChanged || materialChanged) SurfaceIngest.onCarvedChanged(server, pos);
            else SurfaceIngest.onGroundChanged(server, pos);
            server.updateListeners(pos, getCachedState(), getCachedState(), 3);
        }
    }

	@Override
	protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
		super.writeNbt(nbt, registries);
		nbt.put("source", NbtHelper.fromBlockState(source));
		nbt.putLong("mask", mask());
        if (opaqueGeometry != null) nbt.put("hyRender", opaqueGeometry.copy());
        else {
            var info = new NbtCompound();
            info.putInt("schema", CellSnapshot.SCHEMA);
            info.putLong("revision", geometry.revision());
            info.putLong("operation", geometry.lastOperation());
            nbt.put("hyRender", info);
        }
		nbt.putBoolean("organic", organic);
		if (authoredRigid) nbt.putBoolean("authoredRigid", true);
        if (rubble) nbt.putBoolean("rubble", true);
		if(opaqueThermal!=null)nbt.put("thermalDrill",opaqueThermal.copy());
		else if(thermal!=null)nbt.put("thermalDrill",thermal.write());
	}

	@Override
	protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
		long previousMask = mask();
        BlockState previousSource = source;
        boolean previousReadOnly = thermalReadOnly();
		super.readNbt(nbt, registries);
		if (nbt.contains("source")) {
			source = NbtHelper.toBlockState(
					registries.getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BLOCK),
					nbt.getCompound("source"));
		}
		long material = nbt.contains("mask") ? nbt.getLong("mask") : MicroGrid.FULL;
        opaqueGeometry = null;
        if (!nbt.contains("hyRender")) geometry = CellSnapshot.restore(0,material,0,0);
        else {
            var info = nbt.getCompound("hyRender");
            try {
                if (!info.contains("schema", NbtElement.INT_TYPE) || info.getInt("schema") == 0
                        || !info.contains("revision", NbtElement.LONG_TYPE)
                        || !info.contains("operation", NbtElement.LONG_TYPE)
                        || info.getLong("revision") == Long.MAX_VALUE)
                    throw new IllegalArgumentException("Invalid geometry metadata");
                geometry = CellSnapshot.restore(info.getInt("schema"), material,
                        info.getLong("revision"), info.getLong("operation"));
            } catch (IllegalArgumentException unknown) {
                opaqueGeometry = nbt.get("hyRender").copy();
                geometry = CellSnapshot.restore(0,material,0,0);
            }
        }
		authoredRigid = nbt.getBoolean("authoredRigid");
        rubble = authoredRigid && nbt.getBoolean("rubble") && RubblePile.isPile(material);
		organic = !authoredRigid && nbt.getBoolean("organic");
		thermal=null;opaqueThermal=null;
		if(nbt.contains("thermalDrill")){
			var raw=nbt.get("thermalDrill");var decoded=ThermalDrillCell.read(raw);
			if(decoded.isPresent())thermal=decoded.get();else opaqueThermal=raw.copy();
		}
		if (source.getBlock() instanceof CarvedBlock || source.isAir()) source = Blocks.STONE.getDefaultState();
		refreshGeometry();
		// BE packets change geometry without replacing block state. ClientWorld schedules a one-block halo.
		if (world != null && world.isClient) {
			world.updateListeners(pos, getCachedState(), getCachedState(), 3);
            if (previousMask != mask() || previousSource != source || previousReadOnly != thermalReadOnly()) {
                com.terminaldetector.drmd.world.compat.CubicTerrainEdits.changed(world,
                        com.terminaldetector.drmd.d6.D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ()));
            }
		}
	}

	@Override
	public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup registries) {
		return createNbt(registries);
	}

	@Override
	public Packet<ClientPlayPacketListener> toUpdatePacket() {
		return BlockEntityUpdateS2CPacket.create(this);
	}
}
