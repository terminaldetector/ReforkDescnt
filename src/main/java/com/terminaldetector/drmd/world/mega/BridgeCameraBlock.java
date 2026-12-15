package com.terminaldetector.drmd.world.mega;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.network.ModNetworking.BridgeViewPayload;
import com.terminaldetector.drmd.network.ModNetworking.CameraMount;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A passive, six-axis hull cell. No ticker, camera entity, chunk ticket or second world. */
public final class BridgeCameraBlock extends Block {
    public static final MapCodec<BridgeCameraBlock> CODEC = createCodec(BridgeCameraBlock::new);

    public BridgeCameraBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(Properties.FACING, Direction.SOUTH));
    }

    @Override protected MapCodec<? extends Block> getCodec() { return CODEC; }
    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> properties) {
        properties.add(Properties.FACING);
    }
    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        return getDefaultState().with(Properties.FACING, context.getSide());
    }

    private static CameraMount mount(BlockPos pos, BlockState state) {
        return new CameraMount(pos.getX(),pos.getY(),pos.getZ(),state.get(Properties.FACING));
    }

    /** Snapshot on demand. A detached camera belongs solely to its new owner body. */
    public static List<CameraMount> mounts(BlockBodyEntity body) {
        var result = new ArrayList<CameraMount>();
        for (var cell : body.cells()) {
            if (!cell.state().isOf(ModWorldBlocks.SHIP_CAMERA)) continue;
            var lens = mount(cell.pos(), cell.state());
            if (body.getLocalBlock(cell.pos().offset(lens.facing())).isOpaque()) continue;
            result.add(lens);
            if (result.size() == BridgeViewPayload.MAX_MOUNTS) break;
        }
        result.sort(Comparator.comparingInt((CameraMount m) -> switch (m.facing()) {
            case SOUTH -> 0;
            case EAST -> 1;
            case NORTH -> 2;
            case WEST -> 3;
            case UP -> 4;
            case DOWN -> 5;
        }).thenComparing(CameraMount::pos));
        return List.copyOf(result);
    }

    static void openBridge(ServerPlayerEntity pilot, BlockBodyEntity body) {
        if (ServerPlayNetworking.canSend(pilot, BridgeViewPayload.ID))
            send(pilot, body.getId(), -1, mounts(body));
    }

    /** A direct interaction grants one lens, never the pilot's other feeds. */
    public static boolean useLocal(ServerPlayerEntity player, BlockBodyEntity body, BlockPos local) {
        if (body.isRemoved() || player.getWorld() != body.getWorld()
                || !canReach(player,body.localToWorld(Vec3d.ofCenter(local)))) return false;
        var state = body.getLocalBlock(local);
        if (!state.isOf(ModWorldBlocks.SHIP_CAMERA)) return false;
        var lens = mount(local,state);
        if (body.getLocalBlock(local.offset(lens.facing())).isOpaque()) return blocked(player);
        return send(player,body.getId(),0,List.of(lens));
    }

    private static boolean canReach(ServerPlayerEntity player, Vec3d centre) {
        double limit = Math.min(7, player.getBlockInteractionRange() + 1);
        return player.isAlive() && !player.isSpectator() && player.getEyePos().squaredDistanceTo(centre) <= limit*limit;
    }

    private static boolean blocked(ServerPlayerEntity player) {
        player.sendMessage(Text.translatable("message.drmd.camera.blocked"), true);
        return true;
    }

    private static boolean send(ServerPlayerEntity player, int bodyId, int selected, List<CameraMount> mounts) {
        if (!ServerPlayNetworking.canSend(player, BridgeViewPayload.ID)) return false;
        ServerPlayNetworking.send(player, new BridgeViewPayload(player.getWorld().getRegistryKey().getValue(),
                bodyId, selected, mounts));
        return true;
    }

    @Override protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (world.isClient) return ActionResult.SUCCESS;
        if (!(player instanceof ServerPlayerEntity viewer) || !canReach(viewer, Vec3d.ofCenter(pos))) return ActionResult.FAIL;
        var lens = mount(pos,state);
        var front = WorldAccess.of(world).readIfLoaded(pos.offset(lens.facing())).orElse(null);
        if (front == null || front.isOpaque()) blocked(viewer);
        else send(viewer,-1,0,List.of(lens));
        return ActionResult.CONSUME;
    }
}
