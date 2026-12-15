package com.terminaldetector.drmd.world.portal.mirror;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** A single tile shares the native panel BE, travel, rendering, persistence and unlink paths. */
public final class PortalTileBlock extends PortalPanelBlock {
    public static final MapCodec<PortalTileBlock> CODEC = createCodec(PortalTileBlock::new);

    public PortalTileBlock(Settings settings) { super(settings); }
    @Override protected MapCodec<? extends BlockWithEntity> getCodec() { return CODEC; }
    @Override protected String linkHint() { return "tooltip.drmd.portal_tile.link"; }

    @Override protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        var held = player.getMainHandStack();
        if (held.isOf(ModWorldBlocks.PORTAL_ROUTER.asItem())) return super.onUse(state, world, pos, player, hit);
        if (state.get(CHANNEL) != 0 || !held.isEmpty()) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        if (world instanceof ServerWorld server && player instanceof ServerPlayerEntity actor)
            PortalTileLink.use(server, actor, pos, state, hit);
        return ActionResult.CONSUME;
    }
}
