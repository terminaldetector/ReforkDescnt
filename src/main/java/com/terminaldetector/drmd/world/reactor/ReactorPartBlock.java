package com.terminaldetector.drmd.world.reactor;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.List;
import java.util.function.Function;

public class ReactorPartBlock extends Block {
    public static final MapCodec<ReactorPartBlock> CODEC=createCodec(ReactorPartBlock::new);

    public ReactorPartBlock(Settings settings) { super(settings); }

    @Override protected MapCodec<? extends Block> getCodec() { return CODEC; }

    @Override public void appendTooltip(ItemStack stack, Item.TooltipContext context,
                                         List<Text> lines, TooltipType options) {
        super.appendTooltip(stack,context,lines,options);
        lines.add(Text.translatable(getTranslationKey()+".hint"));
        lines.add(Text.translatable("reactor.drmd.inspect"));
    }

    @Override protected ActionResult onUse(BlockState state, World world, BlockPos pos,
                                             PlayerEntity player, BlockHitResult hit) {
        if (player.getMainHandStack().getItem() instanceof BlockItem) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        var access=WorldAccess.of(world);
        inspect(player,pos,p -> access.readIfLoaded(p).orElse(null));
        return ActionResult.CONSUME;
    }

    /** Read through a casing to reach a fully enclosed centre. */
    public static void inspect(PlayerEntity player, BlockPos part, Function<BlockPos,BlockState> grid) {
        var pos=findCore(part,grid);
        if (pos==null) {
            player.sendMessage(Text.translatable("reactor.drmd.detached"),true);
            return;
        }
        var layout=layout(pos,grid);
        if (layout==null) {
            player.sendMessage(Text.translatable("reactor.drmd.unloaded"),true);
            return;
        }
        var cycle=ReactorCoreBlock.cycle(grid.apply(pos));
        var stage=Text.translatable("reactor.drmd.stage."+cycle.stage(),cycle.seconds());
        player.sendMessage(Text.translatable("reactor.drmd.status",stage,cycle.signal(),
                layout.coils(),layout.stabilizers(),layout.emitters()),true);
    }

    private static BlockPos findCore(BlockPos part, Function<BlockPos,BlockState> grid) {
        var state=grid.apply(part);
        if (state==null) return null;
        if (state.isOf(ModWorldBlocks.REACTOR_CORE)) return part;
        for (var dir : Direction.values()) {
            var p=part.offset(dir);
            var near=grid.apply(p);
            if (state.isOf(ModWorldBlocks.REACTOR_EMITTER)) {
                if (near==null || !near.isOf(ModWorldBlocks.REACTOR_COIL)) continue;
                p=p.offset(dir);
                near=grid.apply(p);
            }
            if (near!=null && near.isOf(ModWorldBlocks.REACTOR_CORE)) return p;
        }
        return null;
    }

    /** A null observation is unknown. A missing cube never counts as destroyed material. */
    static ReactorCycle.Layout layout(BlockPos core, Function<BlockPos,BlockState> grid) {
        int coils=0, stabilizers=0, emitters=0;
        for (var dir : Direction.values()) {
            var near=grid.apply(core.offset(dir));
            if (near==null) return null;
            int bit=1<<dir.getId();
            if (near.isOf(ModWorldBlocks.REACTOR_STABILIZER)) stabilizers|=bit;
            if (!near.isOf(ModWorldBlocks.REACTOR_COIL)) continue;
            coils|=bit;
            var far=grid.apply(core.offset(dir,2));
            if (far==null) return null;
            if (far.isOf(ModWorldBlocks.REACTOR_EMITTER)) emitters|=bit;
        }
        return ReactorCycle.Layout.measure(coils,stabilizers,emitters);
    }

    // The exposed end of a stabilizer is a power socket. Only a directly
    // adjacent core can drive it, so a chain of sockets cannot feed itself.
    @Override protected boolean emitsRedstonePower(BlockState state) {
        return this==ModWorldBlocks.REACTOR_STABILIZER;
    }

    @Override protected int getWeakRedstonePower(BlockState state, BlockView view, BlockPos pos, Direction side) {
        if (this!=ModWorldBlocks.REACTOR_STABILIZER || !(view instanceof World world)) return 0;
        var core=WorldAccess.of(world).readIfLoaded(pos.offset(side)).orElse(null);
        return core!=null && core.getBlock() instanceof ReactorCoreBlock ? ReactorCoreBlock.cycle(core).signal() : 0;
    }

    /** Relay a change at the second ring through its coil. */
    @Override protected void neighborUpdate(BlockState state, World world, BlockPos pos,
                                             Block source, BlockPos sourcePos, boolean notify) {
        if (!(world instanceof ServerWorld server)) return;
        if (this==ModWorldBlocks.REACTOR_STABILIZER) {
            if ((source instanceof ReactorCoreBlock || WorldAccess.of(server).readIfLoaded(sourcePos)
                    .filter(s -> s.getBlock() instanceof ReactorCoreBlock).isPresent())
                    && WorldEditSafety.neighbourhoodLoaded(server,pos))
                server.updateNeighborsAlways(pos,this);
            return;
        }
        if (this!=ModWorldBlocks.REACTOR_COIL) return;
        var opposite=pos.add(pos.subtract(sourcePos));
        var stateAt=WorldAccess.of(server).readIfLoaded(opposite).orElse(null);
        if (stateAt!=null && stateAt.isOf(ModWorldBlocks.REACTOR_CORE))
            ReactorCoreBlock.requestCheck(server,opposite,stateAt);
    }
}
