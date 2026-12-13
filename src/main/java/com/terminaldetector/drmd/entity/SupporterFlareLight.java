package com.terminaldetector.drmd.entity;

import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/** Expiry travels with the chunk's native scheduled ticks, independent of the guide and player. */
final class SupporterFlareLight extends Block {
    static final int FLAGS=Block.NOTIFY_LISTENERS|Block.FORCE_STATE;
    static final BooleanProperty CAVE=BooleanProperty.of("cave");
    private static final BooleanProperty DIM=BooleanProperty.of("dim");
    private static final int FADE=20;

    SupporterFlareLight(){
        // Level 11 leaves vanilla snow and ice below their block-light melting threshold.
        super(Settings.create().noCollision().nonOpaque().replaceable().dropsNothing()
            .pistonBehavior(PistonBehavior.DESTROY).luminance(state->state.get(DIM)?6:11));
        setDefaultState(getDefaultState().with(CAVE,false).with(DIM,false));
    }
    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder){
        builder.add(CAVE,DIM);
    }
    @Override protected BlockRenderType getRenderType(BlockState state){return BlockRenderType.INVISIBLE;}
    @Override protected VoxelShape getOutlineShape(BlockState state,BlockView world,BlockPos pos,ShapeContext context){
        return VoxelShapes.empty();
    }
    @Override public void randomDisplayTick(BlockState state,World world,BlockPos pos,Random random){
        // A near-view pulse remains visible in daylight, without sending a server
        // particle stream for every resting flare.
        if(!state.get(DIM)||random.nextBoolean())
            world.addParticle(ParticleTypes.END_ROD,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,0,.005,0);
    }
    @Override protected void onBlockAdded(BlockState state,World world,BlockPos pos,BlockState old,boolean notify){
        if(!world.isClient&&!old.isOf(this))
            world.scheduleBlockTick(pos,this,state.get(DIM)?FADE:SupporterFlare.LIFETIME-FADE);
    }
    @Override protected void scheduledTick(BlockState state,ServerWorld world,BlockPos pos,Random random){
        if(!state.isOf(this)||world.getBlockState(pos)!=state)return;
        if(!state.get(DIM)){
            world.setBlockState(pos,state.with(DIM,true),FLAGS);
            world.scheduleBlockTick(pos,this,FADE);
        }else world.setBlockState(pos,(state.get(CAVE)?Blocks.CAVE_AIR:Blocks.AIR).getDefaultState(),FLAGS);
    }
}
