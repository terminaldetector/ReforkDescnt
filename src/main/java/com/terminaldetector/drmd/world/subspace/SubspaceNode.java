package com.terminaldetector.drmd.world.subspace;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class SubspaceNode extends Block {
    public SubspaceNode(Settings settings) {super(settings);}
    @Override protected ActionResult onUse(BlockState state,World world,BlockPos pos,PlayerEntity player,BlockHitResult hit) {
        if(world.isClient) return ActionResult.SUCCESS;
        if(player instanceof ServerPlayerEntity owner) SubspaceSystem.use(owner,pos);
        return ActionResult.CONSUME;
    }
}
