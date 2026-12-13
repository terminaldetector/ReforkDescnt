package com.terminaldetector.drmd.world.portal.mirror;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** One unticked entry in the chunk's mirror index, independent of the number of coated faces. */
public class MirrorCubeBlock extends BlockWithEntity implements ReflectiveBlock {
    public static final MapCodec<MirrorCubeBlock> CODEC = createCodec(MirrorCubeBlock::new);

    public MirrorCubeBlock(Settings settings) {
        super(settings);
    }

    @Override protected MapCodec<? extends BlockWithEntity> getCodec() { return CODEC; }
    @Override protected BlockRenderType getRenderType(BlockState state) { return BlockRenderType.MODEL; }

    @Override public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new MirrorBlockEntity(pos, state);
    }

    public boolean prismatic() { return false; }

    /** Shared by surface extraction and contact resolution. The two axial caps point in opposite directions. */
    public static boolean reflects(BlockState state, Direction side) {
        return state.getBlock() instanceof MirrorCubeBlock
                && (!state.contains(Properties.AXIS) || state.get(Properties.AXIS) == side.getAxis());
    }

    @Override public @Nullable Vec3d getReflectionNormal(BlockState state, Direction side) {
        return reflects(state, side) ? MirrorReflection.normalFor(side) : null;
    }

    public static final class Prism extends MirrorCubeBlock {
        public static final MapCodec<Prism> CODEC = createCodec(Prism::new);

        public Prism(Settings settings) { super(settings); }
        @Override protected MapCodec<? extends BlockWithEntity> getCodec() { return CODEC; }
        @Override public boolean prismatic() { return true; }
    }

    public static final class Axial extends MirrorCubeBlock {
        public static final MapCodec<Axial> CODEC = createCodec(Axial::new);

        public Axial(Settings settings) {
            super(settings);
            setDefaultState(getDefaultState().with(Properties.AXIS, Direction.Axis.Y));
        }

        @Override protected MapCodec<? extends BlockWithEntity> getCodec() { return CODEC; }

        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(Properties.AXIS);
        }

        @Override public BlockState getPlacementState(ItemPlacementContext context) {
            return getDefaultState().with(Properties.AXIS, context.getSide().getAxis());
        }

        @Override protected BlockState rotate(BlockState state, BlockRotation rotation) {
            var axis = state.get(Properties.AXIS);
            if (axis == Direction.Axis.Y || rotation == BlockRotation.NONE || rotation == BlockRotation.CLOCKWISE_180) {
                return state;
            }
            return state.with(Properties.AXIS, axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        }
    }
}
