package com.terminaldetector.drmd.world.geometry;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.WorldView;

import java.util.List;

/** A full engineered cube made from a material that the legacy terrain adapter would round. */
public final class RigidTerrainBlock extends Block {
    public static final MapCodec<RigidTerrainBlock> CODEC=RecordCodecBuilder.mapCodec(instance -> instance.group(
        BlockState.CODEC.fieldOf("source").forGetter(block -> block.source),
        RigidTerrainBlock.<RigidTerrainBlock>createSettingsCodec()).apply(instance,RigidTerrainBlock::new));
    private final BlockState source;

    public RigidTerrainBlock(BlockState source,Settings settings) {
        super(settings);
        this.source=source;
        setDefaultState(getStateManager().getDefaultState().with(Properties.AXIS,Direction.Axis.Y));
    }

    @Override protected MapCodec<? extends Block> getCodec() { return CODEC; }

    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder) {
        builder.add(Properties.AXIS);
    }

    BlockState fromMaterial(BlockState state) {
        if (state.contains(Properties.AXIS)) {
            var axis=state.get(Properties.AXIS);
            return state.with(Properties.AXIS,source.get(Properties.AXIS)).equals(source)
                ? getDefaultState().with(Properties.AXIS,axis) : null;
        }
        return state.equals(source) ? getDefaultState() : null;
    }

    BlockState material(BlockState state) {
        return source.contains(Properties.AXIS) ? source.with(Properties.AXIS,state.get(Properties.AXIS)) : source;
    }

    @Override protected BlockState rotate(BlockState state,BlockRotation rotation) {
        var axis=state.get(Properties.AXIS);
        if (axis==Direction.Axis.Y || rotation==BlockRotation.NONE || rotation==BlockRotation.CLOCKWISE_180) return state;
        return state.with(Properties.AXIS,axis==Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
    }

    @Override public ItemStack getPickStack(WorldView world,BlockPos pos,BlockState state) {
        return new ItemStack(source.getBlock());
    }

    @Override public List<ItemStack> getDroppedStacks(BlockState state,LootContextParameterSet.Builder context) {
        return material(state).getDroppedStacks(context);
    }
}
