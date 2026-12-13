package com.terminaldetector.drmd.world.babel;

import com.terminaldetector.drmd.entity.ModBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Only the registered positions of the physical panels can operate the infrastructure. */
public class BabelPanel extends Block {
    public BabelPanel(Settings settings){super(settings);}
    @Override protected ActionResult onUse(BlockState state,World world,BlockPos pos,PlayerEntity player,BlockHitResult hit){
        if(world.isClient)return ActionResult.SUCCESS;
        if(player instanceof ServerPlayerEntity owner){
            if(state.isOf(ModBlocks.BABEL_TERMINAL))BabelSystem.terminal(owner,pos);
            else if(state.isOf(ModBlocks.BABEL_RELAY))BabelSystem.repair(owner,pos);
            else BabelLift.use(owner,pos);
        }
        return ActionResult.CONSUME;
    }

    public static final class Relay extends BabelPanel {
        public Relay(Settings settings){
            super(settings);
            setDefaultState(getDefaultState().with(Properties.POWERED,false));
        }
        @Override protected void appendProperties(StateManager.Builder<Block,BlockState> b){b.add(Properties.POWERED);}
        @Override protected void onStateReplaced(BlockState state,World world,BlockPos pos,BlockState next,boolean moved){
            super.onStateReplaced(state,world,pos,next,moved);
            if(!next.isOf(this) && world instanceof ServerWorld server && server.getServer().isOnThread())
                BabelSystem.removed(server,pos);
        }
    }
}
