package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.compat.CubicTerrainEdits;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.fixture.city.CityBlueprint;
import com.terminaldetector.drmd.world.fixture.city.CityManifest;
import com.terminaldetector.drmd.world.fixture.city.OrbitalFieldBlueprint.ObjectSpec;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.world.planet.AuthoredOrbitalCatalogue;
import com.terminaldetector.drmd.world.planet.OrbitalObjectGeometry;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;

/**
 * Turns chunks the server loads into the observed surface the horizon draws.
 *
 * <p>One chunk is one level-0 cell. A load measures the silhouette, material and shallow relief and
 * replaces whatever was there — which is what lets the map follow demolition instead of remembering
 * the tallest thing that ever stood in it.
 *
 * <p>One pass over the chunk's existing heightmap finds the actual top, including narrow
 * structures between the old sample points. Colour comes from that winning column.
 */
public final class SurfaceIngest {
	/** Coarse sections rebuilt per tick — the climb up the levels is spread over ticks. */
	private static final int REBUILD_PER_TICK = 4;
	/** Start a staged save each minute. Evictions drain continuously. */
	private static final int SAVE_PER_TICK = 4;
	private static final int FLUSH_INTERVAL = 20 * 60;
	private static final int MAX_NATIVE_PENDING = 4096;
	private static final int NATIVE_PROBES_PER_TICK = 4;

	private static SurfaceStore store;
	private static ServerWorld storeWorld;
	private static final java.util.LinkedHashMap<Long, Integer> dirtyChunks = new java.util.LinkedHashMap<>();
	private static final NativeRefreshQueue nativePending = new NativeRefreshQueue();
    private static PlanetSurfaceIngest sphere;
	private static List<ObjectSpec> orbitalFootprints = List.of();
	private static Map<Long, OrbitalGroundColumns> orbitalColumns = Map.of();

    private static CompletableFuture<Optional<CityBlueprint.Plan>> restoredPilot;
    private static List<CityBlueprint.Cell> pilotCells=List.of();
    private static boolean pilotColumnsDirty;

	/** Keys only: a failed/unknown probe does not consume work or retain a chunk/ticket. */
	static final class NativeRefreshQueue {
		private final java.util.LinkedHashSet<Long> keys = new java.util.LinkedHashSet<>();
		private volatile long evictions;
		void offer(long key) {
			if (keys.contains(key)) return;
			if (keys.size() == MAX_NATIVE_PENDING) {
				var first = keys.iterator(); first.next(); first.remove(); evictions++;
			}
			keys.add(key);
		}
		java.util.List<Long> rotate(int budget) {
			var result = new java.util.ArrayList<Long>();
			int count = Math.min(Math.max(0, budget), keys.size());
			for (int n = 0; n < count; n++) {
				var first = keys.iterator(); long key = first.next(); first.remove();
				keys.add(key); result.add(key);
			}
			return java.util.List.copyOf(result);
		}
		void acknowledge(long key) { keys.remove(key); }
		int size() { return keys.size(); }
		long evictions() { return evictions; }
		void clear() { keys.clear(); evictions = 0; }
	}

	private SurfaceIngest() {}

	/** The live store, or {@code null} before a world is open. */
	public static SurfaceStore store() {
		return store;
	}

	/** Inspect actual overload without changing the queue or querying a world. */
	public static long nativeRefreshEvictions() { return nativePending.evictions(); }

	/** Optional native callback; independent of skylight configuration or availability. */
	public static void nativeCubeLoaded(WorldChunk chunk, int sectionY) {
		if (!(chunk.getWorld() instanceof ServerWorld world)
				|| !CubicAvailability.onWorldThread(world) || world != storeWorld || store == null) return;
		int minY = D6ChunkPos.chunkToMinBlock(sectionY);
        if (sphere != null)
            sphere.loaded(chunk.getPos().getStartX(), minY, chunk.getPos().getStartZ());
		if (ContinuumAltitudeProfile.applies(world)
				&& !intersectsContinuumGround(minY, minY + D6ChunkPos.CHUNK_SIZE)) return;
		nativePending.offer(chunk.getPos().toLong());
	}

	static boolean intersectsContinuumGround(int minY, int maxY) {
		return minY < ContinuumTerrain.SURFACE_LIMIT_Y && maxY > LunarTerrain.GROUND_MIN_Y;
	}

	public static void onServerStarted(MinecraftServer server) {
		close();
		try {
			Path root = server.getSavePath(WorldSavePath.ROOT).resolve("drmd").resolve("surface");
			store = new SurfaceStore(new CompressedSectionStorage(new FileSectionStorage(root)));
			storeWorld = server.getOverworld();
            var scale = com.terminaldetector.drmd.world.level.PlanetScale.of(storeWorld);
            if (scale != null) sphere = new PlanetSurfaceIngest(scale);
			readCommittedPilot(root.getParent().getParent(),storeWorld);
			syncOrbitalFootprints(storeWorld, store);
			DescentMod.LOGGER.info("Surface store open at {}", root);
		} catch (Exception e) {
			// A world that cannot store its surface still plays; the horizon just stays procedural.
			DescentMod.LOGGER.error("Surface store unavailable — horizon stays procedural", e);
			store = null;
		}
	}

	public static void close() {
        if (sphere != null) sphere.clear();
        sphere = null;
		storeWorld = null;
		nativePending.clear();
		if (store != null) {
			// Shutdown may follow a world edit before the next tick. No world reads here:
			// revoke only observations the unsampled edits could actually have changed.
			dirtyChunks.forEach((key, y) -> revokeStalePeak(store, new ChunkPos(key), y));
		}
		dirtyChunks.clear();
		orbitalFootprints = List.of();
		orbitalColumns = Map.of();
        restoredPilot=null;
        pilotCells=List.of();
        pilotColumnsDirty=false;
		if (store == null) return;
		try {
			store.close();
		} catch (Exception e) {
			DescentMod.LOGGER.error("Surface store did not close cleanly", e);
		}
		store = null;
	}

	/** Chunk load: sample it into level 0. */
	public static void onChunkLoad(ServerWorld world, WorldChunk chunk) {
        measure(world, chunk);
    }

    /** True only after publishing a resolved survey, including confirmed empty ground.
     * A loaded XZ column can still be missing the edited winning cube. */
    private static boolean measure(ServerWorld world, WorldChunk chunk) {
		SurfaceStore live = store;
		if (live == null) return false;
		if (world.getRegistryKey() != World.OVERWORLD) return false;

		int baseX = chunk.getPos().getStartX();
		int baseZ = chunk.getPos().getStartZ();
		int bestY = Integer.MIN_VALUE;
		int bestX = baseX;
		int bestZ = baseZ;
		boolean lunar = WorldLevels.isLunarColumn(world);
		boolean continuum = ContinuumAltitudeProfile.applies(world);
		var orbital = orbitalColumns.get(chunk.getPos().toLong());
		int[] orbitalPeaks = orbital == null ? null : new int[256];
		// Only a complete ordinary column guarantees WORLD_SURFACE is the first
		// non-air block. Orbital exclusions and sparse cubes need the palette walk.
		var bands = orbital == null && CubicAvailability.backend(world) == CubicAvailability.Backend.STOCK
				? new SurfaceRelief.HeightBands() : null;
		if (orbitalPeaks != null) Arrays.fill(orbitalPeaks, Integer.MIN_VALUE);

		for (int sx = 0; sx < 16; sx++) {
			for (int sz = 0; sz < 16; sz++) {
				int x = baseX + sx;
				int z = baseZ + sz;
				int y = chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, x, z);
				if (lunar && y >= LunarTerrain.BASE_Y) {
					return ingestEarthGround(world, chunk, live, LunarTerrain.GROUND_MAX_Y);
				}
				if (continuum && y >= ContinuumTerrain.SURFACE_LIMIT_Y) {
					return ingestEarthGround(world, chunk, live, ContinuumTerrain.SURFACE_LIMIT_Y);
				}
				if (orbital != null && orbital.contains(x, y, z)) {
					orbitalPeaks[sx * 16 + sz] = y;
					continue;
				}
				if (bands != null) bands.add(sx, sz, y);
				if (y > bestY) {
					bestY = y;
					bestX = x;
					bestZ = z;
				}
			}
		}
		if (orbitalPeaks != null) {
			Map<Integer, Boolean> fullCubes = new HashMap<>();
			for (int sx = 0; sx < 16; sx++) {
				for (int sz = 0; sz < 16; sz++) {
					int peak = orbitalPeaks[sx * 16 + sz];
					if (peak <= bestY) continue;
					int x = baseX + sx, z = baseZ + sz;
					int y = belowOrbitalPeak(world, chunk, orbital, fullCubes, x, peak - 1, z, bestY);
					if (y > bestY) { bestY = y; bestX = x; bestZ = z; }
				}
			}
		}
		if (bestY == Integer.MIN_VALUE) {
			// Try again on the next actual cube arrival or edit, not on every idle budget pass.
			if (world == storeWorld) nativePending.acknowledge(chunk.getPos().toLong());
			return false;
		}

		// Chunk.sampleHeightmap names the top block; its physical top face is one above.
		BlockPos top = new BlockPos(bestX, Math.max(world.getBottomY(), bestY), bestZ);
		// A retained native column can have an unavailable winning Y cube. Keep the
		// prior observation until that actual volume is FULL; placeholder AIR is unknown.
		if (!WorldAccess.of(world).isVolumeAvailable(
				D6ChunkPos.ofBlock(top.getX(), top.getY(), top.getZ()))) {
			if (world == storeWorld) nativePending.offer(chunk.getPos().toLong());
			return false;
		}
		if (continuum && (!intersectsContinuumGround(bestY, bestY + 1) || chunk.getBlockState(top).isAir())) {
			// A sparse native heightmap can point to an empty block after a cube changes.
			// Keep the last observation unless the loaded ground sections resolve its replacement.
			return ingestEarthGround(world, chunk, live, ContinuumTerrain.SURFACE_LIMIT_Y);
		}
		var peak = peakAt(chunk, top, orbital);
		int rgb = colourAt(world, chunk, peak.pos());
		if (live.set(baseX, baseZ, storedSurfaceHeight(bestY, world.getBottomY()), rgb, peak.drop(),
				surveyRelief(world, chunk, peak, orbital, bands)))
			SurfaceStreamer.invalidate(SectionKey.of(0,SectionKey.sectionOf(baseX,0),SectionKey.sectionOf(baseZ,0)));
		if (world == storeWorld) nativePending.acknowledge(chunk.getPos().toLong());
        return true;
	}

	record GroundSample(boolean available, BlockPos top) {
		static final GroundSample UNKNOWN = new GroundSample(false, null);
		static final GroundSample EMPTY = new GroundSample(true, null);
	}

	/** A missing cube above a lower solid peak makes the highest ground unknown. */
	static GroundSample highestLunarGround(IntFunction<GroundSample> sampleCube) {
		return highestEarthGround(LunarTerrain.GROUND_MAX_Y, sampleCube);
	}

	static GroundSample highestEarthGround(int top, IntFunction<GroundSample> sampleCube) {
		for (int cubeY = (top - 1) >> 4; cubeY >= LunarTerrain.GROUND_MIN_Y >> 4; cubeY--) {
			var sample = sampleCube.apply(cubeY);
			if (!sample.available() || sample.top() != null) return sample;
		}
		return GroundSample.EMPTY;
	}

	private static boolean ingestEarthGround(ServerWorld world, WorldChunk chunk, SurfaceStore live, int topY) {
		var pos = chunk.getPos();
		var sample = highestEarthGround(topY, cubeY -> {
			if (!CubicAvailability.available(world, new D6ChunkPos(pos.x, cubeY, pos.z))) {
				return GroundSample.UNKNOWN;
			}
			var section = chunk.getSection(world.getSectionIndex(cubeY << 4));
			if (section == null) return GroundSample.UNKNOWN;
			if (section.isEmpty()) return GroundSample.EMPTY;
			// Descend within the first nonempty ground section. Native FULL was checked
			// once for the whole section, so the inner loop needs only palette reads.
			for (int y = 15; y >= 0; y--) {
				for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
					if (!section.getBlockState(x, y, z).isAir()) {
						return new GroundSample(true,
								new BlockPos(pos.getStartX() + x, (cubeY << 4) + y, pos.getStartZ() + z));
					}
				}
			}
			return GroundSample.EMPTY;
		});
		if (!sample.available()) {
			if (world == storeWorld) nativePending.offer(pos.toLong());
			return false;
		}
		int x = pos.getStartX(), z = pos.getStartZ();
		BlockPos top = sample.top();
		var peak = top == null ? null : peakAt(chunk, top, null);
		boolean changed = peak == null ? live.forget(x, z)
				: live.set(x, z, storedSurfaceHeight(top.getY(), world.getBottomY()),
						residentColourAt(chunk, peak.pos()), peak.drop(), surveyRelief(world, chunk, peak, null, null));
		if (changed) SurfaceStreamer.invalidate(SectionKey.of(0, SectionKey.sectionOf(x, 0), SectionKey.sectionOf(z, 0)));
		if (world == storeWorld) nativePending.acknowledge(pos.toLong());
        return true;
	}

	private record Peak(BlockPos pos, int drop) {}

	/** Only a lowered winner requires looking at the rest of the same, already FULL layer.
	 * A taller neighbour at the same integral Y must keep both the silhouette and its tint. */
	private static Peak peakAt(WorldChunk chunk, BlockPos top, OrbitalGroundColumns orbital) {
		int best = topDrop(chunk, top);
		if (best == 0) return new Peak(top, 0);
		var pos = chunk.getPos();
		var at = new BlockPos.Mutable();
		BlockPos winner = top;
		for (int x = pos.getStartX(); x < pos.getStartX() + 16; x++) {
			for (int z = pos.getStartZ(); z < pos.getStartZ() + 16; z++) {
				at.set(x, top.getY(), z);
				if (chunk.getBlockState(at).isAir() || orbital != null && orbital.contains(x, top.getY(), z)) continue;
				int drop = topDrop(chunk, at);
				if (drop < best) {
					best = drop;
					winner = at.toImmutable();
					if (best == 0) return new Peak(winner, 0);
				}
			}
		}
		return new Peak(winner, best);
	}

	private static int topDrop(WorldChunk chunk, BlockPos pos) {
		var state = chunk.getBlockState(pos);
		if (!(state.getBlock() instanceof CarvedBlock) || !state.getFluidState().isEmpty()) return 0;
		// Never hydrate a pending block entity during sparse cube observation.
		if (chunk.getBlockEntities().get(pos) instanceof CarvedBlockEntity carved)
			return carved.geometryReadOnly() ? 0 : missingLayers(carved.mask());
		return pendingDrop(chunk.getBlockEntityNbt(pos));
	}

	/** Survey four rows below the peak, never crossing into an unknown section.
	 * A solid column terminates immediately. Undercuts below it cannot change a top view.
	 * The winning height and material remain available to silhouette consumers. */
	private static long surveyRelief(ServerWorld world, WorldChunk chunk, Peak peak, OrbitalGroundColumns orbital,
			SurfaceRelief.HeightBands bands) {
		if (bands != null && !bands.hasCap()) return 0;
		int y = peak.pos().getY();
		var pos = chunk.getPos();
		var upper = chunk.getSection(world.getSectionIndex(y));
		if (upper == null || upper.isEmpty()) return 0;
		if (bands != null && peak.drop() == 0 && !upper.hasAny(s -> s.getBlock() instanceof CarvedBlock)) {
			int floor = Math.max(y - 3, world.getBottomY());
			if ((floor >> 4) == (y >> 4)) return bands.wholeBlockDetail(floor);
			var base = chunk.getSection(world.getSectionIndex(floor));
			if (base != null && !base.hasAny(s -> s.getBlock() instanceof CarvedBlock))
				return bands.wholeBlockDetail(floor);
		}
		net.minecraft.world.chunk.ChunkSection lower = null;
		boolean checked = false;
		var at = new BlockPos.Mutable();
		int topColumns = 0;
		int[] sums = new int[4];
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
			int wx = pos.getStartX() + x, wz = pos.getStartZ() + z;
			int loss = 0;
			for (int dy = 0; dy < 4; dy++) {
				int row = y - dy;
				boolean below = (row >> 4) != (y >> 4);
				if (below && !checked) {
					checked = true;
					if (row >= world.getBottomY() && CubicAvailability.available(world, new D6ChunkPos(pos.x, row >> 4, pos.z)))
						lower = chunk.getSection(world.getSectionIndex(row));
				}
				var section = below ? lower : upper;
				if (section == null) break;
				var state = section.getBlockState(x, row & 15, z);
				if (state.isAir() || orbital != null && orbital.contains(wx, row, wz)) {
					loss += 64;
					continue;
				}
				if (dy == 0) topColumns++;
				if (state.getBlock() instanceof CarvedBlock && state.getFluidState().isEmpty()) {
					at.set(wx, row, wz);
					if (chunk.getBlockEntities().get(at) instanceof CarvedBlockEntity cell) {
						if (!cell.geometryReadOnly()) loss += skyLoss(cell.mask());
					} else {
						var tag = chunk.getBlockEntityNbt(at);
						if (validPendingMask(tag)) loss += skyLoss(tag.getLong("mask"));
					}
				}
				break;
			}
			sums[(x >> 3) + 2 * (z >> 3)] += Math.max(0, loss - peak.drop() * 16);
		}
		long detail = 0;
		for (int q = 0; q < 4; q++) detail |= (long) ((sums[q] + 8) / 16) << (q * 16);
		return SurfaceRelief.finish(detail, topColumns);
	}

	/** Count empty microvoxels visible from above, excluding sealed cavities. */
	static int skyLoss(long mask) {
		if (mask == 0) return 0; // missing owner
		int open = 0xffff, loss = 0;
		for (int shift = 48; shift >= 0 && open != 0; shift -= 16) {
			open &= ~(int) (mask >>> shift);
			loss += Integer.bitCount(open);
		}
		return loss;
	}

	static int pendingDrop(NbtCompound pending) {
		return validPendingMask(pending) ? missingLayers(pending.getLong("mask")) : 0;
	}

	static boolean validPendingMask(NbtCompound pending) {
		if (pending == null || !"drmd:carved".equals(pending.getString("id"))
				|| !pending.contains("mask", NbtElement.LONG_TYPE)) return false;
		if (pending.contains("hyRender")) {
			var info = pending.getCompound("hyRender");
			if (!info.contains("schema", NbtElement.INT_TYPE) || info.getInt("schema") != CellSnapshot.SCHEMA
					|| !info.contains("revision", NbtElement.LONG_TYPE) || info.getLong("revision") < 0
					|| info.getLong("revision") == Long.MAX_VALUE || !info.contains("operation", NbtElement.LONG_TYPE)) return false;
		}
		return true;
	}

	/** MicroGrid stores 16 contiguous bits per Y layer. Zero is an absent/invalid owner,
	 * never a claim that the block below us is loaded. */
	static int missingLayers(long mask) {
		return mask == 0 ? 0 : Long.numberOfLeadingZeros(mask) / 16;
	}

	private static BlockState surfaceMaterial(WorldChunk chunk, BlockPos pos) {
		var state = chunk.getBlockState(pos);
		if (!(state.getBlock() instanceof CarvedBlock)) return state;
		if (chunk.getBlockEntities().get(pos) instanceof CarvedBlockEntity carved) return carved.source();
		// A column can arrive before its block entities tick. Read only the already
		// resident tag and leave materialisation to the actual chunk lifecycle.
		var pending = chunk.getBlockEntityNbt(pos);
		if (pending != null && "drmd:carved".equals(pending.getString("id"))
				&& pending.contains("source", NbtElement.COMPOUND_TYPE)) {
			var material = NbtHelper.toBlockState(chunk.getWorld().getRegistryManager()
					.getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BLOCK), pending.getCompound("source"));
			if (!(material.getBlock() instanceof CarvedBlock) && !material.isAir()) return material;
		}
		return state;
	}

	static int residentColourAt(WorldChunk chunk, BlockPos pos) {
		var colour = surfaceMaterial(chunk, pos).getMapColor(EmptyBlockView.INSTANCE, pos);
		return colour == null ? 0x4C7638 : colour.color;
	}

	private static int belowOrbitalPeak(ServerWorld world, WorldChunk chunk, OrbitalGroundColumns orbital,
			Map<Integer, Boolean> fullCubes, int x, int y, int z, int bestY) {
		while (y > bestY && y >= world.getBottomY()) {
			int cubeY = y >> 4;
			if (!fullCubes.computeIfAbsent(cubeY, cy -> CubicAvailability.available(world,
				new D6ChunkPos(chunk.getPos().x, cy, chunk.getPos().z)))) break;
			var section = chunk.getSection(world.getSectionIndex(y));
			if (section.isEmpty()) {
				y = (cubeY << 4) - 1;
				continue;
			}
			if (!orbital.contains(x, y, z) && !section.getBlockState(x & 15, y & 15, z & 15).isAir()) return y;
			y--;
		}
		return bestY;
	}

    private static void readCommittedPilot(Path saveRoot,ServerWorld world){
        if(world==null)return;
        var backend=switch(CubicAvailability.backend(world)){
            case STOCK->CityManifest.Backend.STOCK;
            case NATIVE_CUBIC->CityManifest.Backend.NATIVE_CUBIC;
            case UNSUPPORTED->null;
        };
        if(backend==null)return;
        String dimension=world.getRegistryKey().getValue().toString();
        long seed=world.getSeed();
        int bottom=world.getBottomY(),top=world.getTopY();
        restoredPilot=CompletableFuture.supplyAsync(()->{
            try{return CityManifest.readCompletedOrbitalPilot(saveRoot,dimension,seed,bottom,top,backend);}
            catch(IOException invalid){
                DescentMod.LOGGER.debug("Could not classify saved orbital pilot terrain",invalid);
                return Optional.empty();
            }
        });
    }

    /** Called after the original explicit job has durably completed all of its cells. */
    public static void completedOrbitalPilot(ServerWorld world,CityBlueprint.Plan plan){
        if(world!=storeWorld||!CubicAvailability.onWorldThread(world)||plan.anchor().y()<WorldLevels.SKY_TOP
            ||pilotCells.equals(plan.cells()))return;
        pilotCells=plan.cells();
        pilotColumnsDirty=true;
    }

	private static void syncOrbitalFootprints(ServerWorld world, SurfaceStore live) {
		if (world == null) return;
        if(restoredPilot!=null&&restoredPilot.isDone()){
            var read=restoredPilot;
            restoredPilot=null;
            if(!read.isCompletedExceptionally())read.join().ifPresent(plan->completedOrbitalPilot(world,plan));
        }
		var footprints = AuthoredOrbitalCatalogue.surfaceExclusions(world);
		if (!pilotColumnsDirty&&footprints.equals(orbitalFootprints)) return;
		var columns = OrbitalGroundColumns.index(footprints, shape ->
			(shape == OrbitalObjectGeometry.Shape.STATION ? Blocks.IRON_BLOCK : Blocks.STONE)
				.getDefaultState().getMapColor(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).color,
            pilotCells,state->Registries.BLOCK.get(Identifier.of(state)).getDefaultState()
                .getMapColor(EmptyBlockView.INSTANCE,BlockPos.ORIGIN).color);
		for (var entry : columns.entrySet()) {
			var chunk = new ChunkPos(entry.getKey());
			int x = chunk.getStartX(), z = chunk.getStartZ();
			if (entry.getValue().couldBeOldRoof(live.heightAt(x, z, 0), live.colourAt(x, z, 0)) && live.forget(x, z)) {
				SurfaceStreamer.invalidate(SectionKey.of(0, SectionKey.sectionOf(x, 0), SectionKey.sectionOf(z, 0)));
			}
			nativePending.offer(entry.getKey());
		}
		orbitalColumns = columns;
		orbitalFootprints = footprints;
        pilotColumnsDirty=false;
	}

	/** Initial load and edits share the same per-tick sample budget. */
	public static void queueChunkLoad(ServerWorld world,WorldChunk chunk) {
		if (world == storeWorld && store != null && CubicAvailability.onWorldThread(world))
			nativePending.offer(chunk.getPos().toLong());
	}

	private static void refreshAvailable(ServerWorld world,int budget) {
		if (world != storeWorld || !CubicAvailability.onWorldThread(world)) return;
		for (long key : nativePending.rotate(Math.min(budget,NATIVE_PROBES_PER_TICK))) {
			var pos = new net.minecraft.util.math.ChunkPos(key);
			var chunk = CubicAvailability.loadedColumn(world, pos.x, pos.z);
			if (chunk == null) { nativePending.acknowledge(key); continue; }
			onChunkLoad(world,chunk);
		}
	}

	/** Retain existing below-bottom empty sentinels; never promote them into a surface. */
	static int storedSurfaceHeight(int sampledY, int bottomY) {
		if (sampledY == Integer.MIN_VALUE || sampledY < bottomY) return sampledY;
		return Math.addExact(sampledY, 1);
	}

	private static int colourAt(ServerWorld world, WorldChunk chunk, BlockPos pos) {
		try {
			var mapColour = surfaceMaterial(chunk, pos).getMapColor(world, pos);
			return mapColour == null ? 0x4C7638 : mapColour.color;
		} catch (Exception e) {
			// getMapColor can reach for neighbours; a chunk edge during load is not worth a crash.
			return 0x4C7638;
		}
	}

	/**
	 * Something changed the ground here — re-sample the chunk and let it be sent again.
	 *
	 * <p>This is the loop that makes destruction show up on the horizon: a wall coming down changes
	 * the cell, the cell rebuilds the coarse levels above it downward, and the section goes back into
	 * the streamer's queue for everyone who had already been given the old one.
	 */
	public static void onGroundChanged(ServerWorld world, BlockPos pos) {
		if (!CubicAvailability.onWorldThread(world)) return;
        com.terminaldetector.drmd.world.geometry.TerrainChanges.committed(world, pos);
        com.terminaldetector.drmd.world.planet.AuthoredOrbitalCatalogue.changed(world,pos);
		SurfaceStore live = store;
		if (live == null || world != storeWorld) return;
        if (sphere != null) sphere.edited(pos.getX(),pos.getY(),pos.getZ());
		if (ContinuumAltitudeProfile.applies(world) && !intersectsContinuumGround(pos.getY(), pos.getY() + 1)) return;
		if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return;
		dirtyChunks.merge(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4), pos.getY(), Math::max);
	}

	/** Mask-only commits bypass BCC's block-state listener. Notify the exact XYZ cube
	 * even on the Moon and even if the optional Earth observation store is unavailable. */
	public static void onCarvedChanged(ServerWorld world, BlockPos pos) {
		if (!CubicAvailability.onWorldThread(world)) return;
		CubicTerrainEdits.changed(world, D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ()));
		onGroundChanged(world, pos);
	}

	private static void revokeStalePeak(SurfaceStore live, ChunkPos pos, int changedY) {
		int x = pos.getStartX(), z = pos.getStartZ();
		if (live.forgetAffectedPeak(x, z, changedY))
			SurfaceStreamer.invalidate(SectionKey.of(0, SectionKey.sectionOf(x, 0), SectionKey.sectionOf(z, 0)));
	}

	/** Server tick: climb the levels a little, and write back now and then. */
	public static void tick(MinecraftServer server) {
		SurfaceStore live = store;
		if (live == null) return;
        ServerWorld world=server.getOverworld();
        if (sphere != null && world == storeWorld) sphere.tick(world, live, server.getTicks());
		syncOrbitalFootprints(world, live);
		int remaining = REBUILD_PER_TICK;
		// Edits under an active player take priority. Never retain a chunk or request
		// a ticket just to refresh an observation after the column has gone away.
		while (world != null && remaining > 0 && !dirtyChunks.isEmpty()) {
			var edit = dirtyChunks.pollFirstEntry();
			remaining--;
			var pos = new ChunkPos(edit.getKey());
			var loaded = CubicAvailability.loadedColumn(world, pos.x, pos.z);
            // Only committed edits can revoke a previous peak on a failed probe.
            // Ordinary sparse loads still retain their last trustworthy observation.
            if (loaded == null || !measure(world, loaded)) revokeStalePeak(live, pos, edit.getValue());
		}
		if(world!=null && remaining>0) refreshAvailable(world,remaining);
		live.rebuildDirty(REBUILD_PER_TICK,SurfaceStreamer::invalidate);
		live.saveStep(SAVE_PER_TICK, server.getTicks() % FLUSH_INTERVAL == 0);
	}
}
