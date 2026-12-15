package com.terminaldetector.drmd.world.reactor;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import static com.terminaldetector.drmd.world.reactor.ReactorCycle.*;

/** One ordinary block state travels through world saves, local palettes and landing. */
public final class ReactorCoreBlock extends ReactorPartBlock {
    public static final MapCodec<ReactorCoreBlock> CODEC=createCodec(ReactorCoreBlock::new);
    public static final IntProperty STAGE=IntProperty.of("stage",COMPACT,SPENT);
    private static final IntProperty PULSES=IntProperty.of("pulses",0,MAX_PULSES);
    private static final BooleanProperty LARGE=BooleanProperty.of("large");

    public ReactorCoreBlock(Settings settings) {
        super(settings.luminance(state -> switch (state.get(STAGE)) {
            case STATION -> 15;
            case SHIP, CRITICAL -> 12;
            case COMPACT -> 8;
            default -> 0;
        }));
        setDefaultState(withCycle(getDefaultState(),stable(COMPACT)));
    }

    @Override protected MapCodec<? extends Block> getCodec() { return CODEC; }

    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder) {
        builder.add(STAGE,PULSES,LARGE);
    }

    static ReactorCycle cycle(BlockState state) {
        return new ReactorCycle(state.get(STAGE),state.get(PULSES),state.get(LARGE));
    }

    public static BlockState withCycle(BlockState state, ReactorCycle cycle) {
        return state.with(STAGE,cycle.stage()).with(PULSES,cycle.pulses()).with(LARGE,cycle.station());
    }

    public static boolean powered(BlockState state) {
        return state.getBlock() instanceof ReactorCoreBlock && state.get(STAGE)<=STATION;
    }

    @Override protected boolean emitsRedstonePower(BlockState state) { return true; }

    @Override protected int getWeakRedstonePower(BlockState state, BlockView world, BlockPos pos, Direction side) {
        return cycle(state).signal();
    }

    @Override protected int getStrongRedstonePower(BlockState state, BlockView world, BlockPos pos, Direction side) {
        return cycle(state).signal();
    }

    static void requestCheck(ServerWorld world, BlockPos pos, BlockState state) {
        // Critical clocks have their own pending pulse. Changes to wiring must
        // neither consume time nor repeatedly postpone the deadline.
        if (state.get(STAGE)<CRITICAL) world.scheduleBlockTick(pos,state.getBlock(),1);
    }

    @Override protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state,world,pos,old,notify);
        if (world instanceof ServerWorld server && !old.isOf(this)) {
            if (state.get(STAGE)==CRITICAL) server.scheduleBlockTick(pos,this,PULSE_TICKS);
            else requestCheck(server,pos,state);
        }
    }

    @Override protected void neighborUpdate(BlockState state, World world, BlockPos pos,
                                             Block source, BlockPos sourcePos, boolean notify) {
        if (world instanceof ServerWorld server) requestCheck(server,pos,state);
    }

    @Override protected void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        if (state.get(STAGE)==SPENT) return;
        var access=WorldAccess.of(world);
        var layout=layout(pos,p -> access.readIfLoaded(p).orElse(null));
        if (layout==null || !WorldEditSafety.neighbourhoodLoaded(world,pos)) {
            world.scheduleBlockTick(pos,this,PULSE_TICKS);
            return;
        }
        var before=cycle(state);
        var next=before.advance(layout);
        if (next.equals(before)) return;
        if (!world.setBlockState(pos,withCycle(state,next),Block.NOTIFY_ALL)) {
            world.scheduleBlockTick(pos,this,PULSE_TICKS);
            return;
        }
        announce(world,Vec3d.ofCenter(pos),before,next);
        if (next.stage()==CRITICAL) world.scheduleBlockTick(pos,this,PULSE_TICKS);
    }

    /** Audible local alert, visible discharge and a persistent power cut. No
     * area edits, chunk tickets or synthetic explosion on a player-built grid. */
    static void announce(ServerWorld world, Vec3d point, ReactorCycle before, ReactorCycle next) {
        if (next.stage()!=CRITICAL && before.stage()!=CRITICAL) return;
        boolean spent=next.stage()==SPENT, alert=next.stage()==CRITICAL;
        world.spawnParticles(spent ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.ELECTRIC_SPARK,
                point.x,point.y,point.z,spent ? 1 : 28,1,1,1,.08);
        world.playSound(null,point.x,point.y,point.z,
                alert ? SoundEvents.BLOCK_NOTE_BLOCK_BELL.value() : spent
                        ? SoundEvents.BLOCK_BEACON_DEACTIVATE : SoundEvents.BLOCK_BEACON_ACTIVATE,
                SoundCategory.BLOCKS,1.5f,alert ? 1.8f-next.pulses()*.25f : 1f);
        var msg=Text.translatable(alert ? "reactor.drmd.alert" : spent
                ? "reactor.drmd.burnout" : "reactor.drmd.restored",next.seconds());
        for (var player : world.getPlayers())
            if (player.squaredDistanceTo(point)<48*48) player.sendMessage(msg,true);
    }
}
