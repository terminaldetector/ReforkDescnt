package com.terminaldetector.drmd.world.portal.mirror;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** One coated face and an unticked entry in the same chunk index as the framed mirrors. */
public final class MirrorPanelBlock extends BlockWithEntity implements ReflectiveBlock {
    public static final DirectionProperty FACING = Properties.FACING;
    public static final MapCodec<MirrorPanelBlock> CODEC = createCodec(MirrorPanelBlock::new);

    public MirrorPanelBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override protected MapCodec<? extends BlockWithEntity> getCodec() { return CODEC; }
    @Override protected BlockRenderType getRenderType(BlockState state) { return BlockRenderType.MODEL; }

    @Override public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new MirrorBlockEntity(pos, state);
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        Direction side = context.getSide();
        // A click on the thin edge extends a sheet even beyond the supporting wall.
        if (!context.canReplaceExisting() && !context.shouldCancelInteraction()) {
            var clicked = context.getWorld().getBlockState(context.getBlockPos().offset(side.getOpposite()));
            if (clicked.isOf(this) && clicked.get(FACING).getAxis() != side.getAxis()) {
                side = clicked.get(FACING);
            }
        }
        return getDefaultState().with(FACING, side);
    }

    @Override protected BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.with(FACING, mirror.apply(state.get(FACING)));
    }

    @Override protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return MirrorPanelGeometry.shape(state.get(FACING));
    }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return MirrorPanelGeometry.shape(state.get(FACING));
    }

    @Override protected boolean isSideInvisible(BlockState state, BlockState adjacent, Direction side) {
        return side.getAxis() != state.get(FACING).getAxis()
                && adjacent.isOf(this) && adjacent.get(FACING) == state.get(FACING);
    }

    @Override public Vec3d getReflectionNormal(BlockState state) {
        return MirrorReflection.normalFor(state.get(FACING));
    }

    @Override public @Nullable Vec3d getReflectionNormal(BlockState state, Direction side) {
        return side == state.get(FACING) ? getReflectionNormal(state) : null;
    }

    @Override public void appendTooltip(ItemStack stack, Item.TooltipContext context, List<Text> lines, TooltipType options) {
        super.appendTooltip(stack, context, lines, options);
        lines.add(Text.translatable("tooltip.drmd.mirror_panel.place"));
        lines.add(Text.translatable("tooltip.drmd.mirror_panel.extend"));
    }
}
