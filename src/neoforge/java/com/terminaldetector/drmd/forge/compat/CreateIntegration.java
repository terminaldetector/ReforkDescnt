package com.terminaldetector.drmd.forge.compat;

import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.CreateAssembly;
import com.terminaldetector.drmd.world.contraption.mechanism.ShaftDrive;
import com.terminaldetector.drmd.forge.event.player.UseBlockCallback;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.engineer.DrillRigBlock;
import com.terminaldetector.drmd.world.engineer.TunnelDrillRigBlock;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.WorldChunk;

/** Only link Create classes after the loader reports Create and registries are populated. */
public final class CreateIntegration {
    private CreateIntegration() {}

    public static void install() {
        // Create first discards brittle roots and empty colliders. A narrow or temporarily
        // unavailable carrier still needs the normal unmovable-block error and coordinates.
        BlockMovementChecks.registerBrittleCheck(state ->
                CreateAssembly.ownsGeometry(state) ? CheckResult.FAIL : CheckResult.PASS);
        BlockMovementChecks.registerMovementNecessaryCheck((state, world, pos) ->
                CreateAssembly.ownsGeometry(state) ? CheckResult.SUCCESS : CheckResult.PASS);
        BlockMovementChecks.registerMovementAllowedCheck((state, world, pos) -> movement(state));
        var wrench = Identifier.of("create", "wrench");
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(level instanceof ServerWorld world) || player.isSpectator()
                    || !wrench.equals(Registries.ITEM.getId(player.getStackInHand(hand).getItem()))) return ActionResult.PASS;
            var pos = hit.getBlockPos();
            var column = CubicAvailability.fullColumnAt(world, D6ChunkPos.ofBlock(pos.getX(),pos.getY(),pos.getZ()));
            if (column == null) return ActionResult.PASS;
            var state = column.getBlockState(pos);
            if (!CreateAssembly.ownsGeometry(state)) return ActionResult.PASS;
            player.sendMessage(Text.translatable(CreateAssembly.canTransferCut(world, pos, state)
                    ? "message.drmd.mechanism.create_cut" : "message.drmd.mechanism.cut_locked"), true);
            return ActionResult.FAIL;
        });
        ShaftDrive.install(CreateIntegration::shaftRpm);
        DescentMod.LOGGER.info("Ungravity registered Create contraption movement rules and kinetic shaft inputs");
    }

    // Sample the existing network, including clutches and overstress, without ticking it
    // or creating a block entity, a network node, or a loading ticket on behalf of a body.
    static double shaftRpm(ServerWorld world, BlockPos shaft, Direction towardsDrive) {
        var cube = D6ChunkPos.ofBlock(shaft.getX(), shaft.getY(), shaft.getZ());
        var chunk = CubicAvailability.fullColumnAt(world, cube);
        if (chunk == null) return Double.NaN;
        var state = chunk.getBlockState(shaft);
        if (!(state.getBlock() instanceof IRotate rotate)
                || rotate.getRotationAxis(state) != towardsDrive.getAxis()
                || !rotate.hasShaftTowards(world, shaft, state, towardsDrive)) return Double.NaN;
        var entity = chunk.getBlockEntity(shaft, WorldChunk.CreationType.CHECK);
        if (!(entity instanceof KineticBlockEntity kinetic) || entity.isRemoved() || entity.getWorld() != world)
            return Double.NaN;
        if (!kinetic.hasNetwork() || kinetic.needsSpeedUpdate() || kinetic.isOverStressed()) return 0;
        return KineticBlockEntity.convertToDirection(kinetic.getSpeed(), towardsDrive);
    }

    // Keep active scheduled work and spatial links at their source coordinates.
    // PASS leaves the final decision to Create and other addons, including for idle rigs.
    static CheckResult movement(BlockState state) {
        if (state.isOf(ModWorldBlocks.DRILL_RIG) && state.get(DrillRigBlock.ACTIVE)
                || state.isOf(ModWorldBlocks.TUNNEL_DRILL_RIG) && state.get(TunnelDrillRigBlock.ACTIVE)
                || state.isOf(ModWorldBlocks.PORTAL_PANEL) || state.isOf(ModWorldBlocks.CHARGED_MIRROR)
                || state.isOf(ModWorldBlocks.GRAVITY_GENERATOR) || CreateAssembly.ownsGeometry(state))
            return CheckResult.FAIL;
        return CheckResult.PASS;
    }
}
