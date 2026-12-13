package com.terminaldetector.drmd.world.contraption.mechanism;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;

/** Separate linear actuator; zero power coasts and reversal retracts the stage. */
public final class LinearDriveBlock extends MechanicalBearingBlock {
    public static final MapCodec<LinearDriveBlock> CODEC=createCodec(LinearDriveBlock::new);
    public LinearDriveBlock(Settings settings){super(settings);setDefaultState(getDefaultState().with(Properties.POWER,0).with(Properties.INVERTED,false).with(ShaftDrive.INPUT,false));}
    @Override protected MapCodec<? extends Block> getCodec(){return CODEC;}
    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder){super.appendProperties(builder);builder.add(Properties.POWER,Properties.INVERTED,ShaftDrive.INPUT);}
}
