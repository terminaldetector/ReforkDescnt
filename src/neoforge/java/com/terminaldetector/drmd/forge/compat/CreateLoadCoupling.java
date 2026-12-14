package com.terminaldetector.drmd.forge.compat;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.kinetics.base.KineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.WorldView;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.List;

/** A real, removable Create consumer between a network and a stationary
 * Ungravity bearing. The only kinetic member we change is our own block entity. */
public final class CreateLoadCoupling extends KineticBlock implements IBE<CreateLoadCoupling.Consumer> {
    public static final Identifier ID=Identifier.of(DescentMod.MOD_ID,"create_load_coupling");
    private static final MapCodec<CreateLoadCoupling> CODEC=createCodec(CreateLoadCoupling::new);
    private static CreateLoadCoupling block;
    private static BlockEntityType<Consumer> type;

    /** Listeners are installed only under NeoForge with Create present. */
    public static void register(RegisterEvent event) {
        event.register(RegistryKeys.BLOCK,ID,() -> block=new CreateLoadCoupling(Settings.copy(Blocks.IRON_BLOCK).strength(4.5f)));
        event.register(RegistryKeys.BLOCK_ENTITY_TYPE,ID,() ->
                type=BlockEntityType.Builder.create(Consumer::new,block).build(null));
        event.register(RegistryKeys.ITEM,ID,() -> new BlockItem(block,new Item.Settings()) {
            @Override public void appendTooltip(ItemStack stack,TooltipContext context,List<Text> tooltip,TooltipType type) {
                tooltip.add(Text.translatable("tooltip.drmd.mechanism.coupling"));
            }
        });
    }

    public static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(com.terminaldetector.drmd.weapon.items.ModItems.GROUP_KEY))
            event.add(block);
    }

    private CreateLoadCoupling(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(Properties.FACING,Direction.NORTH));
    }
    @Override protected MapCodec<? extends Block> getCodec() { return CODEC; }
    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder) { builder.add(Properties.FACING); }
    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        return getDefaultState().with(Properties.FACING,context.getSide());
    }
    @Override public Direction.Axis getRotationAxis(BlockState state) { return state.get(Properties.FACING).getAxis(); }
    @Override public boolean hasShaftTowards(WorldView view,BlockPos pos,BlockState state,Direction side) {
        // This is a terminal consumer. There is no through-shaft on the workpiece side.
        return side==state.get(Properties.FACING).getOpposite();
    }
    @Override protected boolean areStatesKineticallyEquivalent(BlockState a,BlockState b) {
        return a.isOf(this) && b.isOf(this) && a.get(Properties.FACING)==b.get(Properties.FACING);
    }
    @Override public net.minecraft.block.entity.BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new Consumer(pos,state);
    }
    @Override public Class<Consumer> getBlockEntityClass() { return Consumer.class; }
    @Override public BlockEntityType<Consumer> getBlockEntityType() { return type; }

    public static final class Consumer extends KineticBlockEntity {
        private float load;
        private long lastSample=Long.MIN_VALUE;

        private Consumer(BlockPos pos,BlockState state) { super(CreateLoadCoupling.type,pos,state); }

        /** Create saves this exact coefficient as AddedStress and subtracts
         * that previous contribution when the member rejoins after unloading. */
        @Override public float calculateStressApplied() {
            lastStressApplied=load;
            return load;
        }

        @Override protected void read(NbtCompound nbt, RegistryWrapper.WrapperLookup registries, boolean clientPacket) {
            super.read(nbt,registries,clientPacket);
            load=Float.isFinite(lastStressApplied) ? Math.clamp(lastStressApplied,0f,256f) : 0;
            lastSample=Long.MIN_VALUE;
        }

        @Override public void initialize() {
            super.initialize();
            if (load>0 && getWorld() instanceof ServerWorld world) lastSample=world.getTime();
        }

        @Override public void tick() {
            super.tick();
            if (load==0 || !(getWorld() instanceof ServerWorld world)) return;
            // A workpiece may have unloaded, detached or broken independently
            // of its socket. A normal solver visit renews demand even on overload.
            long now=world.getTime();
            if (lastSample!=now && lastSample!=now-1) applyDemand(0);
        }

        boolean sample(ServerWorld world,Direction outward) {
            var mount=BodyJointRegistry.get(world).worldBearingAt(getPos().offset(outward));
            var body=mount==null || mount.outward()!=outward ? null
                    : BodySpatialIndex.find(world,mount.owner()).orElse(null);
            float required=body==null ? 0 : mount.loadPerRpm(body);
            lastSample=world.getTime();
            return applyDemand(required) && required>0;
        }

        private boolean applyDemand(float required) {
            if (!hasNetwork()) {
                if (required==0) load=0;
                return false;
            }
            if (needsSpeedUpdate()) return false;
            var network=getOrCreateNetwork();
            // updateStressFor inserts missing members. Never call it before
            // Create has attached this BE, including during a chunk reload.
            var active=network.members.get(this);
            if (active==null) return false;
            if (required==load && active==required) return true;
            load=required;
            network.updateStressFor(this,calculateStressApplied());
            markDirty();
            sendData();
            return true;
        }
    }
}
