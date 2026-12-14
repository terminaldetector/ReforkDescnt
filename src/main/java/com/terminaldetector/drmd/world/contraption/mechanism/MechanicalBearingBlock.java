package com.terminaldetector.drmd.world.contraption.mechanism;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;

/** FACING is the outward material attachment axis, in the containing grid. */
public class MechanicalBearingBlock extends Block {
    public static final DirectionProperty FACING=Properties.FACING;
    public static final MapCodec<MechanicalBearingBlock> CODEC=createCodec(MechanicalBearingBlock::new);
    public MechanicalBearingBlock(Settings settings){super(settings);setDefaultState(getDefaultState().with(FACING,Direction.NORTH));}
    @Override protected MapCodec<? extends Block> getCodec(){return CODEC;}
    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder){builder.add(FACING);}
    @Override protected void onStateReplaced(BlockState state,World world,BlockPos pos,BlockState next,boolean moved) {
        // Removing and rebuilding at the same coordinates in one tick is still
        // a disconnection. Tentative Forge snapshots are verified by the solve.
        if (world instanceof ServerWorld server && server.getServer().isOnThread()
                && !server.captureBlockSnapshots && !server.restoringBlockSnapshots
                && (!next.isOf(this) || next.get(FACING)!=state.get(FACING)))
            BodyJointRegistry.get(server).socketRemoved(pos);
        super.onStateReplaced(state,world,pos,next,moved);
    }
    @Override public BlockState getPlacementState(ItemPlacementContext context){return getDefaultState().with(FACING,context.getSide());}
}
