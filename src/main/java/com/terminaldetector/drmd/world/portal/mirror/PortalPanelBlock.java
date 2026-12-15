package com.terminaldetector.drmd.world.portal.mirror;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** A four-block native portal face anchored to one thin panel. */
public class PortalPanelBlock extends BlockWithEntity {
	public static final DirectionProperty FACING = Properties.FACING;
	/** Client-visible cue only — the actual link data lives in {@link PortalPanelBlockEntity}. */
	public static final BooleanProperty LINKED = BooleanProperty.of("linked");
	public static final net.minecraft.state.property.IntProperty CHANNEL=net.minecraft.state.property.IntProperty.of("channel",0,2);
	public static final MapCodec<PortalPanelBlock> CODEC = createCodec(PortalPanelBlock::new);

	/**
	 * Half the panel's in-plane span — 2 either side of the anchor block makes a 4-wide portal.
	 * Public because two other places need exactly this number: {@link PortalPanelBlockEntity} carries
	 * travellers across this span, and the client draws the portal's face at this size. A second copy
	 * of it anywhere could drift from the one the portal is actually shaped from.
	 */
	public static final double HALF_SPAN = 2.0;
    public static double span(BlockState state) {
        return state.getBlock() instanceof PortalTileBlock ? .5 : HALF_SPAN;
    }
    /** Measured along the normal from the centre of the AIR cell adjacent to the wall. */
    public static final double PROJECTED_OFFSET = -0.5 + 1.0 / 16;
    public static Vec3d projectedFace(BlockPos anchor, Vec3d normal) {
        return Vec3d.ofCenter(anchor).add(normal.multiply(PROJECTED_OFFSET));
    }
    public static Vec3d face(BlockPos pos, Vec3d normal, BlockState state) {
        return state.getBlock() instanceof PortalPanelBlock && state.get(CHANNEL) != 0
                ? projectedFace(pos,normal) : Vec3d.ofCenter(pos).add(normal.multiply(.5));
    }

	public PortalPanelBlock(Settings settings) {
		super(settings);
		setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(LINKED, false).with(CHANNEL,0));
	}

	@Override
	protected MapCodec<? extends BlockWithEntity> getCodec() {
		return CODEC;
	}

	@Override
	protected net.minecraft.block.BlockRenderType getRenderType(BlockState state) {
		return net.minecraft.block.BlockRenderType.MODEL;
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(FACING, LINKED, CHANNEL);
	}

	@Nullable
	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		return getDefaultState().with(FACING, ctx.getSide());
	}

	@Override
	public void appendTooltip(ItemStack stack, Item.TooltipContext context, List<Text> lines, TooltipType type) {
		super.appendTooltip(stack, context, lines, type);
		lines.add(Text.translatable(linkHint()));
		lines.add(Text.translatable("tooltip.drmd.portal_panel.cancel"));
	}

	@Override
	public void onPlaced(World world, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.onPlaced(world, pos, state, placer, stack);
		if (placer instanceof ServerPlayerEntity player && state.get(CHANNEL) == 0 && !state.get(LINKED))
			player.sendMessage(Text.translatable(linkHint()), true);
	}

    protected String linkHint() { return "tooltip.drmd.portal_panel.link"; }

	@Override
	protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
		// Vanilla also calls onUse before trying a held item's own action. Leave tools,
		// placeable blocks, food and the old keys to their normal interaction paths.
		ItemStack held = player.getMainHandStack();
		boolean programming = held.isOf(ModWorldBlocks.PORTAL_ROUTER.asItem());
		if (state.get(CHANNEL) != 0 || !programming && !held.isEmpty()
				&& (held.getItem().getClass() != Item.class || held.getMaxUseTime(player) > 0)) return ActionResult.PASS;
		if (world.isClient) return ActionResult.SUCCESS;
		if (world instanceof ServerWorld server && player instanceof ServerPlayerEntity actor) {
			if (programming) PortalRouterBlock.record(server, actor, pos, hit);
			else StaticPortalActivation.use(server, actor, pos, hit);
		}
		return ActionResult.CONSUME;
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state,BlockView world,BlockPos pos,ShapeContext context) {
		return state.get(LINKED)?VoxelShapes.empty():getOutlineShape(state,world,pos,context);
	}

	@Override
	protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		if (state.get(CHANNEL) != 0 && !(this instanceof PortalTileBlock)) {
            double t = .5 + PROJECTED_OFFSET;
            return switch (state.get(FACING)) {
                case UP -> VoxelShapes.cuboid(-1.5,0,-1.5,2.5,t,2.5);
                case DOWN -> VoxelShapes.cuboid(-1.5,1-t,-1.5,2.5,1,2.5);
                case SOUTH -> VoxelShapes.cuboid(-1.5,-1.5,0,2.5,2.5,t);
                case NORTH -> VoxelShapes.cuboid(-1.5,-1.5,1-t,2.5,2.5,1);
                case EAST -> VoxelShapes.cuboid(0,-1.5,-1.5,t,2.5,2.5);
                case WEST -> VoxelShapes.cuboid(1-t,-1.5,-1.5,1,2.5,2.5);
            };
        }
        double min = .5 - span(state), max = .5 + span(state);
        return switch (state.get(FACING)) {
            case DOWN -> VoxelShapes.cuboid(min,0,min,max,.1,max);
            case UP -> VoxelShapes.cuboid(min,.9,min,max,1,max);
            case NORTH -> VoxelShapes.cuboid(min,min,0,max,max,.1);
            case SOUTH -> VoxelShapes.cuboid(min,min,.9,max,max,1);
            case WEST -> VoxelShapes.cuboid(0,min,min,.1,max,max);
            case EAST -> VoxelShapes.cuboid(.9,min,min,1,max,max);
        };
	}

		/** World-space bounds of the four-block panel, including its anchor thickness. */
	public static Box panelBox(BlockPos pos, Direction facing) {
		Vec3d c = Vec3d.ofCenter(pos);
		return switch (facing.getAxis()) {
			case X -> new Box(c.x - 0.5, c.y - HALF_SPAN, c.z - HALF_SPAN, c.x + 0.5, c.y + HALF_SPAN, c.z + HALF_SPAN);
			case Y -> new Box(c.x - HALF_SPAN, c.y - 0.5, c.z - HALF_SPAN, c.x + HALF_SPAN, c.y + 0.5, c.z + HALF_SPAN);
			case Z -> new Box(c.x - HALF_SPAN, c.y - HALF_SPAN, c.z - 0.5, c.x + HALF_SPAN, c.y + HALF_SPAN, c.z + 0.5);
		};
	}

	@Nullable
	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new PortalPanelBlockEntity(pos, state);
	}

	@Nullable
	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world, BlockState state, BlockEntityType<T> type) {
		// Retire saved foreign attachments even on inactive panels.
		if (world.isClient) return null;
		return validateTicker(type, com.terminaldetector.drmd.entity.ModBlockEntities.PORTAL_PANEL,
				PortalPanelBlockEntity::tick);
	}

	/** Ambient glow while linked — purely cosmetic, client-only, same idiom as {@code LocatorPanelBlock}. */
	@Override
	public void randomDisplayTick(BlockState state, World world, BlockPos pos, Random random) {
		if (!state.get(LINKED) || random.nextInt(4) != 0) return;
		Direction facing = state.get(FACING);
		Vec3d n = Vec3d.of(facing.getVector());
		Vec3d c = face(pos,n,state).add(n.multiply(.02));
		double u = (random.nextDouble() - 0.5) * 1.8 * span(state);
		double v = (random.nextDouble() - 0.5) * 1.8 * span(state);
		Vec3d spread = switch (facing.getAxis()) {
			case X -> new Vec3d(0, u, v);
			case Y -> new Vec3d(u, 0, v);
			case Z -> new Vec3d(u, v, 0);
		};
		world.addParticle(ParticleTypes.REVERSE_PORTAL, c.x + spread.x, c.y + spread.y, c.z + spread.z, 0, 0.01, 0);
	}

	@Override
	protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
		if (!state.isOf(newState.getBlock()) && world instanceof ServerWorld sw
				&& world.getBlockEntity(pos) instanceof PortalPanelBlockEntity be) {
			LegacyPortalEntities.detach(sw, be.getAttachedEntityId());
			if(be.projectorOwner()!=null)com.terminaldetector.drmd.world.portal.gun.PortalGunState.get(sw).removed(be.projectorOwner(),be.projectorSlot(),pos);
			if (be.address() == null || !PortalNetwork.get(sw).removed(sw, pos, be))
				unlinkPartner(sw, pos, be.getLinkPartnerPos(), be.getLinkPartnerDim());
		}
		super.onStateReplaced(state, world, pos, newState, moved);
	}

	/**
	 * Record a working link with no portal entity behind it — see {@code ChargedMirrorBlock.linkNatively}
	 * for why this exists at all. Same shape here, for this block's own types.
	 */
	static void linkNatively(ServerWorld world, BlockPos a, BlockPos b) {
		markLinked(world, a, null, b, world.getRegistryKey());
		markLinked(world, b, null, a, world.getRegistryKey());
		DiagTrace.record("portal", "panels linked natively: " + a + " <-> " + b);
	}

	/**
	 * Break the far end of a link when this end is removed.
	 *
	 * <p>A link is a pair, and half of one is not a smaller link — it is a block that claims to be
	 * linked and silently is not. Natively that only misleads; with ImmPtl the far {@code Portal}
	 * entity outlives the block it was anchored to and goes on carrying people into a wall.
	 *
	 * <p>Only breaks a link that still points back here. The far block may have been re-linked to
	 * someone else in the meantime, and that link is not this one's to cut.
	 *
	 * <p>Same dimension only, like everything else here: reaching into another world from inside a
	 * block removal would mean loading its chunks at the worst possible moment.
	 */
	private static void unlinkPartner(ServerWorld world, BlockPos self,
			@Nullable BlockPos partnerPos, @Nullable RegistryKey<World> partnerDim) {
		if (partnerPos == null) return;
		if (partnerDim != null && !partnerDim.equals(world.getRegistryKey())) return;
		if(com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(partnerPos).isEmpty())return;
		BlockState partner = world.getBlockState(partnerPos);
		if (!(partner.getBlock() instanceof PortalPanelBlock) || !partner.get(LINKED)) return;
		if (world.getBlockEntity(partnerPos) instanceof PortalPanelBlockEntity partnerBe) {
			if (partnerBe.getLinkPartnerPos() != null && !partnerBe.getLinkPartnerPos().equals(self)) return;
			{
				LegacyPortalEntities.detach(world, partnerBe.getAttachedEntityId());
			}
			partnerBe.clearLink();
		}
		DiagTrace.record("portal", "panel link broken: " + self + " removed, so " + partnerPos + " unlinked");
		world.setBlockState(partnerPos, partner.with(LINKED, false), Block.NOTIFY_LISTENERS);
	}

	/** Mirrors {@link ChargedMirrorBlock#markLinked} exactly, for this block's own entity/state types. */
	public static void markLinked(ServerWorld world, BlockPos pos, UUID portalEntityId,
			BlockPos partnerPos, RegistryKey<World> partnerDim) {
		if (world.getBlockEntity(pos) instanceof PortalPanelBlockEntity be) {
			be.setLink(portalEntityId, partnerPos, partnerDim);
		}
		BlockState state = world.getBlockState(pos);
		if (state.getBlock() instanceof PortalPanelBlock) {
			world.setBlockState(pos, state.with(LINKED, true), Block.NOTIFY_LISTENERS);
		}
	}
}
