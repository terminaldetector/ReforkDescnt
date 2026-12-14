package com.terminaldetector.drmd.world.micro;

import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldView;
import net.minecraft.world.explosion.Explosion;
import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.geometry.RigidTerrainBlock;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.terminaldetector.drmd.hyrender.physics.RigidCellShape;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.ArrayVoxelShape;
import net.minecraft.util.shape.BitSetVoxelSet;

import java.util.List;
import java.util.Map;
import java.util.IdentityHashMap;

/**
 * A block with a hole in it.
 *
 * <p>What a damaged block becomes once the damage is meant to be a shape rather than a texture. It
 * holds no material of its own — the block it replaced lives in its {@link CarvedBlockEntity}, which
 * is what makes a carved wall still drop planks and still sound like wood.
 *
 * <p>The collision shape comes from the mask, so a hole shot through a wall is a hole you can fly
 * through. Shapes are cached by mask: there are only so many shapes a block can be in, the same few
 * recur across a whole battlefield, and rebuilding a {@link VoxelShape} for every collision query
 * would cost more than the damage system saves.
 */
public class CarvedBlock extends BlockWithEntity implements net.minecraft.block.Waterloggable {
	public static final MapCodec<CarvedBlock> CODEC = createCodec(CarvedBlock::new);

	/** Occupancy is the entire key only for flat, authored geometry. Never retain a world or owner. */
	private static final LoadingCache<Long, EngineeredShape> SHAPES = CacheBuilder.newBuilder()
			.maximumSize(4096).build(CacheLoader.from(EngineeredShape::new));

	public CarvedBlock(Settings settings) {
		super(settings);
        setDefaultState(getStateManager().getDefaultState().with(net.minecraft.state.property.Properties.WATERLOGGED,false)
            .with(net.minecraft.state.property.Properties.LEVEL_1_8,8).with(net.minecraft.state.property.Properties.FALLING,false));
	}

    @Override protected void appendProperties(net.minecraft.state.StateManager.Builder<Block,BlockState> builder){builder.add(net.minecraft.state.property.Properties.WATERLOGGED,net.minecraft.state.property.Properties.LEVEL_1_8,net.minecraft.state.property.Properties.FALLING);}
    public static boolean water(net.minecraft.fluid.Fluid fluid){return fluid==net.minecraft.fluid.Fluids.WATER||fluid==net.minecraft.fluid.Fluids.FLOWING_WATER;}
    public static BlockState withFluid(BlockState state,net.minecraft.fluid.FluidState fluid){
        boolean wet=water(fluid.getFluid());return state.with(net.minecraft.state.property.Properties.WATERLOGGED,wet)
            .with(net.minecraft.state.property.Properties.LEVEL_1_8,wet?fluid.getLevel():8)
            .with(net.minecraft.state.property.Properties.FALLING,wet&&fluid.get(net.minecraft.fluid.FlowableFluid.FALLING));
    }
    @Override public net.minecraft.fluid.FluidState getFluidState(BlockState state){
        if(!state.get(net.minecraft.state.property.Properties.WATERLOGGED))return super.getFluidState(state);
        int level=state.get(net.minecraft.state.property.Properties.LEVEL_1_8);boolean falling=state.get(net.minecraft.state.property.Properties.FALLING);
        return level==8&&!falling?net.minecraft.fluid.Fluids.WATER.getStill(false):net.minecraft.fluid.Fluids.FLOWING_WATER.getFlowing(level,falling);
    }
    @Override public BlockState getStateForNeighborUpdate(BlockState state,net.minecraft.util.math.Direction direction,BlockState neighbour,net.minecraft.world.WorldAccess world,BlockPos pos,BlockPos neighbourPos){
        if(state.get(net.minecraft.state.property.Properties.WATERLOGGED)){var fluid=getFluidState(state).getFluid();world.scheduleFluidTick(pos,fluid,fluid.getTickRate(world));}
        return super.getStateForNeighborUpdate(state,direction,neighbour,world,pos,neighbourPos);
    }
    private static boolean admitsWater(BlockView world,BlockPos pos){
        if(world instanceof World actual&&!com.terminaldetector.drmd.world.edit.WorldEditSafety.neighbourhoodLoaded(actual,pos))return false;
        if(!(world.getBlockEntity(pos)instanceof CarvedBlockEntity carved)||carved.thermalReadOnly()||carved.mask()==MicroGrid.FULL)return false;
        var key=com.terminaldetector.drmd.world.geometry.HybridTerrain.snapshot(world,pos,carved.getRenderData());
        return com.terminaldetector.drmd.world.geometry.MicroWaterVolume.of(key).fillable();
    }
    @Override public boolean canFillWithFluid(net.minecraft.entity.player.PlayerEntity player,BlockView world,BlockPos pos,BlockState state,net.minecraft.fluid.Fluid fluid){
        return water(fluid)&&!state.get(net.minecraft.state.property.Properties.WATERLOGGED)&&admitsWater(world,pos);
    }
    @Override public boolean tryFillWithFluid(net.minecraft.world.WorldAccess world,BlockPos pos,BlockState state,net.minecraft.fluid.FluidState fluid){
        if(!canFillWithFluid(null,world,pos,state,fluid.getFluid()))return false;
        if(!world.isClient()){
            if(!world.setBlockState(pos,withFluid(state,fluid),Block.NOTIFY_ALL))return false;
            world.scheduleFluidTick(pos,fluid.getFluid(),fluid.getFluid().getTickRate(world));
        }return true;
    }
    @Override public ItemStack tryDrainFluid(net.minecraft.entity.player.PlayerEntity player,net.minecraft.world.WorldAccess world,BlockPos pos,BlockState state){
        if(!state.get(net.minecraft.state.property.Properties.WATERLOGGED)||!getFluidState(state).isStill())return ItemStack.EMPTY;
        if(!world.setBlockState(pos,withFluid(state,net.minecraft.fluid.Fluids.EMPTY.getDefaultState()),Block.NOTIFY_ALL))return ItemStack.EMPTY;
        return new ItemStack(net.minecraft.item.Items.WATER_BUCKET);
    }

	@Override
	protected MapCodec<? extends BlockWithEntity> getCodec() {
		return CODEC;
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new CarvedBlockEntity(pos, state);
	}

	/** Meshed into terrain sections through Forge model data. */
	@Override
	public BlockRenderType getRenderType(BlockState state) {
		return BlockRenderType.MODEL;
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos,
									  net.minecraft.block.ShapeContext context) {
		return shapeAt(world, pos);
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos,
										net.minecraft.block.ShapeContext context) {
		return shapeAt(world, pos);
	}

	@Override
	public VoxelShape getCameraCollisionShape(BlockState state, BlockView world, BlockPos pos,
											  net.minecraft.block.ShapeContext context) {
		return shapeAt(world, pos);
	}

	@Override
	public float getAmbientOcclusionLightLevel(BlockState state, BlockView world, BlockPos pos) {
		return 1.0f;
	}

	@Override
	public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
		if(uncutHeat(world,pos) instanceof CarvedBlockEntity carved)return carved.source().isTransparent(world,pos);
		return true;
	}
	@Override
	public int getOpacity(BlockState state,BlockView world,BlockPos pos){
		if(uncutHeat(world,pos) instanceof CarvedBlockEntity carved)return carved.source().getOpacity(world,pos);
		return super.getOpacity(state,world,pos);
	}
	private static BlockEntity uncutHeat(BlockView world,BlockPos pos){
		var entity=world.getBlockEntity(pos);
		return entity instanceof CarvedBlockEntity carved&&carved.mask()==MicroGrid.FULL
			&&(carved.thermalReadOnly()||carved.thermal()!=null&&carved.thermal().bores().isEmpty())?carved:null;
	}

	// These vanilla cube_all states have one opaque sprite, no facing, tint, storage,
	// gravity or active properties. A modded tag alone cannot guarantee those invariants.
	private static final Map<Block, RigidMaterial> MATERIALS = materialTable();
    // Contact/thermal properties do not grant permission to rotate, detach,
    // render opaquely or replace the original state of a partial block.
    private static final Map<Block, RigidMaterial> SURFACES = surfaceTable();

    private static Map<Block,RigidMaterial> surfaceTable() {
        var surfaces = new IdentityHashMap<Block,RigidMaterial>(MATERIALS);
        for (var block : List.of(Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.GRASS_BLOCK, Blocks.CLAY,
                Blocks.ROOTED_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUD, Blocks.SAND,
                Blocks.RED_SAND, Blocks.GRAVEL, Blocks.MOSS_BLOCK, Blocks.SOUL_SOIL, Blocks.SNOW_BLOCK))
            surfaces.put(block, RigidMaterial.SOIL);
        for (var block : List.of(Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.FROSTED_ICE))
            surfaces.put(block, RigidMaterial.ICE);
        for (var block : List.of(Blocks.GLASS, Blocks.TINTED_GLASS, Blocks.GLASS_PANE))
            surfaces.put(block, RigidMaterial.GLASS);
        for (var block : List.of(Blocks.COPPER_BLOCK, Blocks.EXPOSED_COPPER, Blocks.WEATHERED_COPPER,
                Blocks.OXIDIZED_COPPER, Blocks.IRON_BARS, Blocks.CHAIN))
            surfaces.put(block, RigidMaterial.METAL);
        return surfaces;
    }

	private static Map<Block, RigidMaterial> materialTable() {
		var table = new IdentityHashMap<Block, RigidMaterial>();
		for (var block : List.of(Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE,
                Blocks.TUFF, Blocks.CALCITE, Blocks.NETHERRACK, Blocks.END_STONE, Blocks.TERRACOTTA,
                Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA,
                Blocks.BRICKS, Blocks.STONE_BRICKS,
				Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.MOSSY_STONE_BRICKS,
				Blocks.CRACKED_STONE_BRICKS, Blocks.DEEPSLATE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS,
				Blocks.DEEPSLATE_TILES, Blocks.CRACKED_DEEPSLATE_TILES,
				Blocks.POLISHED_ANDESITE, Blocks.POLISHED_GRANITE, Blocks.POLISHED_DIORITE))
			table.put(block, RigidMaterial.MASONRY);
		for (var block : List.of(Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.BIRCH_PLANKS,
				Blocks.JUNGLE_PLANKS, Blocks.ACACIA_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.MANGROVE_PLANKS,
				Blocks.CHERRY_PLANKS, Blocks.BAMBOO_PLANKS, Blocks.CRIMSON_PLANKS, Blocks.WARPED_PLANKS))
			table.put(block, RigidMaterial.TIMBER);
		for (var block : List.of(Blocks.WHITE_CONCRETE, Blocks.ORANGE_CONCRETE, Blocks.MAGENTA_CONCRETE,
				Blocks.LIGHT_BLUE_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.LIME_CONCRETE,
				Blocks.PINK_CONCRETE, Blocks.GRAY_CONCRETE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.CYAN_CONCRETE,
				Blocks.PURPLE_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.BROWN_CONCRETE, Blocks.GREEN_CONCRETE,
				Blocks.RED_CONCRETE, Blocks.BLACK_CONCRETE))
			table.put(block, RigidMaterial.CONCRETE);
		for (var block : List.of(Blocks.IRON_BLOCK, Blocks.GOLD_BLOCK, Blocks.NETHERITE_BLOCK,
                Blocks.WAXED_COPPER_BLOCK, Blocks.WAXED_EXPOSED_COPPER, Blocks.WAXED_WEATHERED_COPPER,
                Blocks.WAXED_OXIDIZED_COPPER))
            table.put(block, RigidMaterial.METAL);
        return table;
	}

	public static RigidMaterial materialProfile(BlockState source) {
		if (source == null) return RigidMaterial.DEFAULT;
        var state = OrganicMaterials.materialSource(source);
        var block = state.getBlock();
        var known = SURFACES.get(block);
        if (known != null) return known;
        if (block instanceof net.minecraft.block.StainedGlassBlock
                || block instanceof net.minecraft.block.StainedGlassPaneBlock) return RigidMaterial.GLASS;
        if (block instanceof net.minecraft.block.PillarBlock && state.isIn(net.minecraft.registry.tag.BlockTags.LOGS))
            return RigidMaterial.LOG;
        return RigidMaterial.DEFAULT;
	}

	public static boolean timber(BlockState source) {
		return materialProfile(source) == RigidMaterial.TIMBER;
	}

	/** Unwrapped materials whose flat lattice can pass between the world and a moving body.
	 * Terrain materials require the authored flag, even when they share the same sprite. */
	public static boolean rigidMaterial(BlockState source) {
		return source != null && MATERIALS.containsKey(source.getBlock());
	}

	/** These vanilla blocks are construction even without a second authored palette state. */
	public static boolean constructionMaterial(BlockState source) {
		return rigidMaterial(source) && !NaturalGeometry.applies(source);
	}

    /** Forge invokes this after the break permission event, including bare-hand
     * removal where the stone carrier itself cannot be harvested. */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, World world, BlockPos pos,
                                       net.minecraft.entity.player.PlayerEntity player, boolean willHarvest,
                                       net.minecraft.fluid.FluidState fluid) {
        var claim = world instanceof ServerWorld server && player instanceof net.minecraft.server.network.ServerPlayerEntity actor
                ? RubbleRecovery.capture(server,pos,actor) : null;
        // Partial authored blocks have no vanilla drop. Only their unspent mask can become rubble.
        var piece = world instanceof ServerWorld && player instanceof net.minecraft.server.network.ServerPlayerEntity actor
                && actor.interactionManager.getGameMode() == net.minecraft.world.GameMode.SURVIVAL
                && world.getBlockEntity(pos) instanceof CarvedBlockEntity cell
                && MasonryRubble.eligible(state,cell) ? cell : null;
        long remaining = piece == null ? 0 : piece.mask();
        boolean removed = super.onDestroyedByPlayer(state,world,pos,player,willHarvest,fluid);
        if (removed && claim != null) claim.commit((ServerWorld)world,pos);
        else if (removed && piece != null && piece.isRemoved())
            MasonryRubble.release((ServerWorld)world,pos,piece.source(),remaining,player.getEyePos());
        return removed;
    }

	/** What it drops is what the block it used to be drops. */
	@Override
	public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
		BlockEntity be = builder.getOptional(net.minecraft.loot.context.LootContextParameters.BLOCK_ENTITY);
		if (be instanceof CarvedBlockEntity carved) {
			BlockState src = carved.source();
			// A fraction of transferable masonry cannot produce a whole block when mined.
			if (carved.authoredRigid() && rigidMaterial(src) && carved.mask() != MicroGrid.FULL) return List.of();
			// A source carrying itself recurses here forever the moment anything asks for a drop —
			// see the guard in replace() that stops it from being written in the first place. This
			// is only reachable from a save that already has that corruption from before the guard
			// existed; an empty drop is the safe fallback, not a real answer for "what was this."
			if (src.getBlock() instanceof CarvedBlock) return List.of();
			return src.getDroppedStacks(builder);
		}
		return super.getDroppedStacks(state, builder);
	}

	@Override
	public ItemStack getPickStack(WorldView world, BlockPos pos, BlockState state) {
		BlockEntity be = world.getBlockEntity(pos);
		if (be instanceof CarvedBlockEntity carved) {
			return new ItemStack(carved.source().getBlock());
		}
		return super.getPickStack(world, pos, state);
	}

	@Override
	public float getBlastResistance() {
		return 0.5f;
	}

	@Override
	public void onDestroyedByExplosion(World world, BlockPos pos, Explosion explosion) {
		super.onDestroyedByExplosion(world, pos, explosion);
	}

	private static VoxelShape shapeAt(BlockView world, BlockPos pos) {
		BlockEntity be = world.getBlockEntity(pos);
		if (!(be instanceof CarvedBlockEntity carved)) return VoxelShapes.fullCube();
		if (carved.organic()) return carved.organicShape(world);
		long mask = carved.geometry().mask();
		// Legacy cold fractures can have rounded cuts. Explicit rigid construction stays on the lattice.
		if (carved.authoredRigid() || mask == MicroGrid.FULL) return shapeOf(mask);
		return carved.organicShape(world);
	}

	public static VoxelShape shapeOf(long mask) {
		if (mask == MicroGrid.FULL) return VoxelShapes.fullCube();
		if (mask == MicroGrid.EMPTY) return VoxelShapes.empty();
		return SHAPES.getUnchecked(mask);
	}

	/** Reuse the same immutable occupancy proxy in world and moving body queries. */
	public static RigidCellShape rigidProxy(long mask) {
		return SHAPES.getUnchecked(mask).proxy;
	}

	/** Vanilla motion queries read the same occupancy bits as the compact box and ray queries. */
	private static final class EngineeredShape extends ArrayVoxelShape {
		private final RigidCellShape proxy;

		EngineeredShape(long mask) {
			super(cells(mask), axis(), axis(), axis());
			proxy = new RigidCellShape(mask);
		}

		private static double[] axis() {
			return new double[]{0, .25, .5, .75, 1};
		}

		private static BitSetVoxelSet cells(long mask) {
			var cells = new BitSetVoxelSet(MicroGrid.EDGE, MicroGrid.EDGE, MicroGrid.EDGE);
			for (; mask != 0; mask &= mask - 1) {
				int bit = Long.numberOfTrailingZeros(mask);
				cells.set(bit & 3, bit >>> 4, (bit >>> 2) & 3);
			}
			return cells;
		}

		@Override public void forEachBox(VoxelShapes.BoxConsumer visitor) {
			for (var b : proxy.boxes()) {
				visitor.consume(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
			}
		}

		@Override public BlockHitResult raycast(Vec3d start, Vec3d end, BlockPos pos) {
			var hit = proxy.raycast(start.x - pos.getX(), start.y - pos.getY(), start.z - pos.getZ(),
					end.x - pos.getX(), end.y - pos.getY(), end.z - pos.getZ());
			if (hit == null) return null;
			return new BlockHitResult(start.lerp(end, hit.fraction()),
					Direction.getFacing(hit.nx(), hit.ny(), hit.nz()), pos, hit.inside());
		}
	}

	/**
	 * Put a carved block where an ordinary one was, remembering what it was.
	 *
	 * <p>{@code pos} being carved already is routine, not an edge case: the Descent shaft's own
	 * boundary chamfer and a drill bore can both cross the same corner, and two passes of the drill
	 * itself do the same. {@code source} is only ever the true material on the <em>first</em> carve —
	 * on every carve after that, {@code world.getBlockState(pos)} is this very block, and wrapping a
	 * carved block's default state as if it were the material it drops made {@code getDroppedStacks}
	 * call itself through that "source" with no base case. The real source and the intersection of
	 * both masks — only what both passes still leave solid — replace it instead.
	 *
	 * @return the block entity holding the shape, or {@code null} if the swap did not take (including
	 *         when the two masks no longer share any solid cell, so the block breaks outright)
	 */
	public static CarvedBlockEntity replace(ServerWorld world, BlockPos pos, BlockState source, long mask) {
		if (!com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world)
				|| com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(pos).isEmpty()) return null;
		var previous = world.getBlockEntity(pos);
		if (!(previous instanceof CarvedBlockEntity) && !BlockDamage.isDamageable(world,pos,source)) return null;
		boolean authoredRigid = source.getBlock() instanceof RigidTerrainBlock || constructionMaterial(source);
		boolean organic = !authoredRigid && (source.getBlock() instanceof OrganicBlock || NaturalGeometry.applies(source));
		BlockState trueSource = OrganicMaterials.materialSource(source);
		long combinedMask = mask;
		if (previous instanceof CarvedBlockEntity existing) {
			if (existing.thermalReadOnly()) return null;
			trueSource = existing.source();
			combinedMask = mask & existing.mask();
			organic = existing.naturalSurface();
			authoredRigid = existing.authoredRigid();
		}
		// Belt and suspenders against a save that already carries the self-reference this guards
		// against above: unwrapping it here too means fixed data, not just no more of it.
		if (trueSource.getBlock() instanceof CarvedBlock) {
			trueSource = Blocks.STONE.getDefaultState();
		}
		if (combinedMask == MicroGrid.EMPTY) {
			world.breakBlock(pos.toImmutable(), true, null);
			return null;
		}
        var retainedFluid=world.getFluidState(pos);
		world.setBlockState(pos, withFluid(com.terminaldetector.drmd.entity.ModWorldBlocks.CARVED.getDefaultState(),retainedFluid),
				Block.NOTIFY_ALL);
		BlockEntity be = world.getBlockEntity(pos);
		if (!(be instanceof CarvedBlockEntity carved)) return null;
		carved.init(trueSource, combinedMask, organic, authoredRigid);
		return carved;
	}

	@Override
	protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
		if (!state.isOf(next.getBlock()) && world instanceof ServerWorld server) MicroStore.get(server).clear(pos);
		super.onStateReplaced(state, world, pos, next, moved);
	}

	/** Compatibility entry point for callers that only carry engineered stone. */
    public static boolean restoreRigid(ServerWorld world, BlockPos pos,
                                       com.terminaldetector.drmd.hyrender.core.CellSnapshot cut) {
        return restoreRigid(world, pos, Blocks.STONE.getDefaultState(), cut);
    }

    /** Keep the original material and edit receipt when changing owners. */
    public static boolean restoreRigid(ServerWorld world, BlockPos pos, BlockState source,
                                       com.terminaldetector.drmd.hyrender.core.CellSnapshot cut) {
        if (!rigidMaterial(source) || cut == null || cut.mask() == MicroGrid.EMPTY || cut.mask() == MicroGrid.FULL
                || !com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world)
                || !world.getWorldBorder().contains(pos) || world.isOutOfHeightLimit(pos)
                || com.terminaldetector.drmd.world.access.WorldAccess.of(world)
                        .readIfLoaded(pos).filter(BlockState::isAir).isEmpty()) return false;
        var target = com.terminaldetector.drmd.entity.ModWorldBlocks.CARVED.getDefaultState();
        if (!world.setBlockState(pos, target, Block.FORCE_STATE)) return false;
        if (world.getBlockEntity(pos) instanceof CarvedBlockEntity carved && carved.getCachedState() == target) {
            carved.restoreRigid(world, source, cut);
            return true;
        }
        if (world.getBlockState(pos) == target) world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.FORCE_STATE);
        return false;
    }

    /** Whole again: put the original block back. */
	public static void restore(ServerWorld world, BlockPos pos) {
		if (!com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world)
				|| com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(pos).isEmpty()) return;
		if (!(world.getBlockEntity(pos) instanceof CarvedBlockEntity carved) || carved.thermalReadOnly()) return;
		BlockState source = carved.source();
		if (carved.authoredRigid()) {
			var rigid = OrganicMaterials.rigid(source);
			if (rigid != null) source = rigid;
		}
		if (source.getBlock() instanceof CarvedBlock) source = Blocks.STONE.getDefaultState();
		world.setBlockState(pos, source, Block.NOTIFY_ALL);
	}

	@Override
	public <T extends BlockEntity> net.minecraft.block.entity.BlockEntityTicker<T> getTicker(
			World world, BlockState state, BlockEntityType<T> type) {
		return null; // Nothing to tick: the shape only changes when something hits it.
	}
	@Override
	protected void scheduledTick(BlockState state,ServerWorld world,BlockPos pos,net.minecraft.util.math.random.Random random){
		if(world.getBlockEntity(pos) instanceof CarvedBlockEntity carved&&!carved.thermalReadOnly()&&carved.thermal()!=null&&carved.thermal().heat()>0){
			var thermal=carved.thermal();
			if(world.getTime()>=thermal.coolAt()){
				if(thermal.bores().isEmpty()&&carved.mask()==MicroGrid.FULL)restore(world,pos);
				else carved.setThermal(thermal.bores().isEmpty()?null:thermal.cooled());
			}
			else world.scheduleBlockTick(pos,this,(int)Math.max(1,Math.min(ThermalDrillCell.COOL_TICKS,thermal.coolAt()-world.getTime())));
		}
	}
}
