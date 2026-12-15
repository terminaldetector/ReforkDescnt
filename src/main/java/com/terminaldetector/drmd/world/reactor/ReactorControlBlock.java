package com.terminaldetector.drmd.world.reactor;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;

/** A controller placed against a reactor draws from its hull. Existing saves
 * and free-standing controllers keep their original self-contained supply. */
public final class ReactorControlBlock extends Block {
    public static final MapCodec<ReactorControlBlock> CODEC=createCodec(ReactorControlBlock::new);
    public static final BooleanProperty LINKED=BooleanProperty.of("linked");

    public ReactorControlBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(LINKED,false));
    }

    @Override protected MapCodec<? extends Block> getCodec() { return CODEC; }

    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder) {
        builder.add(LINKED);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        var support=context.getBlockPos().offset(context.getSide().getOpposite());
        var attached=WorldAccess.of(context.getWorld()).readIfLoaded(support)
                .filter(s -> s.getBlock() instanceof ReactorPartBlock).isPresent();
        return getDefaultState().with(LINKED,attached);
    }
}
