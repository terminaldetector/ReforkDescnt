package com.terminaldetector.drmd.forge.compat;

import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.gearbox.GearboxBlockEntity;
import com.simibubi.create.content.kinetics.transmission.SplitShaftBlockEntity;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.CreateAssembly;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock;
import com.terminaldetector.drmd.world.contraption.mechanism.ShaftDrive;
import com.terminaldetector.drmd.forge.event.player.UseBlockCallback;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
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
        BlockMovementChecks.registerMovementAllowedCheck((state, world, pos) -> {
            // A physical stage keeps its socket in the world. Moving the backing
            // shaft is legal and simply removes power from that stage.
            boolean coupling = state.getBlock() instanceof CreateLoadCoupling;
            if ((state.getBlock() instanceof MechanicalBearingBlock || coupling) && world instanceof ServerWorld server
                    && (!server.getServer().isOnThread() || BodyJointRegistry.get(server).occupiedSocket(
                            coupling ? pos.offset(state.get(Properties.FACING)) : pos))) return CheckResult.FAIL;
            return movement(state);
        });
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
        CreateAssembly.installShaftAdapter(CreateIntegration::detachedShaft);
        DescentMod.LOGGER.info("Ungravity registered Create contraption movement rules and kinetic shaft inputs");
    }

    // Never turn an owned or powered machine into a state-only item. Create
    // re-establishes the network on landing from the restored axis and neighbours.
    private static boolean detachedShaft(net.minecraft.block.entity.BlockEntity owner) {
        if (!(owner instanceof KineticBlockEntity kinetic) || !(owner.getWorld() instanceof ServerWorld world)
                || kinetic.hasSource() || kinetic.hasNetwork() || kinetic.needsSpeedUpdate()
                || kinetic.getSpeed() != 0 || kinetic.isOverStressed()) return false;
        var tag = kinetic.createNbt(world.getRegistryManager());
        // Attachments and data components can belong to a third-party mod. Refuse
        // transfer rather than silently losing them when the shaft is detached.
        for (var field : tag.getKeys()) {
            if (!field.equals("Speed") && !field.equals("NeedsSpeedUpdate")) return false;
        }
        return true;
    }

    // Sample the existing network, including clutches and overstress, without ticking it
    // or creating a block entity, a network node, or a loading ticket on behalf of a body.
    static double shaftRpm(ServerWorld world, BlockPos shaft, Direction towardsDrive) {
        var cube = D6ChunkPos.ofBlock(shaft.getX(), shaft.getY(), shaft.getZ());
        var chunk = CubicAvailability.fullColumnAt(world, cube);
        if (chunk == null) return Double.NaN;
        var state = chunk.getBlockState(shaft);
        if (!(state.getBlock() instanceof IRotate rotate)) return Double.NaN;
        boolean coupling=state.getBlock() instanceof CreateLoadCoupling;
        if (coupling ? state.get(Properties.FACING)!=towardsDrive
                : !rotate.hasShaftTowards(world, shaft, state, towardsDrive)) return Double.NaN;
        var entity = chunk.getBlockEntity(shaft, WorldChunk.CreationType.CHECK);
        if (!(entity instanceof KineticBlockEntity kinetic) || entity.isRemoved() || entity.getWorld() != world
                || !entity.getPos().equals(shaft) || entity.getCachedState() != state) return Double.NaN;
        // A gearbox's block axis is the pair of faces WITHOUT shafts. Other
        // supported drives expose only their rotation axis to this adapter.
        if (!(kinetic instanceof GearboxBlockEntity) && rotate.getRotationAxis(state) != towardsDrive.getAxis())
            return Double.NaN;
        // Demand must reach the real consumer before reading the speed. An
        // overloaded network holds its load until a workpiece actually leaves.
        if (coupling && (!(kinetic instanceof CreateLoadCoupling.Consumer consumer)
                || !consumer.sample(world,towardsDrive))) return 0;
        if (!kinetic.hasNetwork() || kinetic.needsSpeedUpdate() || kinetic.isOverStressed()) return 0;
        float speed = kinetic.getSpeed();
        if (speed == 0 || !Float.isFinite(speed)) return 0;
        if (kinetic.hasSource()) {
            // The saved network id alone is insufficient during a chunk reload.
            // Never ticket a source column or wake a missing upstream machine.
            var source = kinetic.source;
            var upstream = CubicAvailability.fullColumnAt(world,
                    D6ChunkPos.ofBlock(source.getX(),source.getY(),source.getZ()));
            if (upstream == null || !(upstream.getBlockEntity(source, WorldChunk.CreationType.CHECK)
                    instanceof KineticBlockEntity input) || input.isRemoved() || input.getWorld() != world
                    || !kinetic.network.equals(input.network) || input.needsSpeedUpdate() || input.isOverStressed()
                    || input.getSpeed() == 0) return 0;
        } else if (!kinetic.isSource()) return 0;

        // The parent BE stores the input RPM, even while the output clutch is
        // disconnected or a gearshift is reversing. Read the contacting face.
        if (kinetic instanceof SplitShaftBlockEntity split) {
            if (!split.hasSource()) return 0;
            speed *= split.getRotationSpeedModifier(towardsDrive);
        } else if (kinetic instanceof GearboxBlockEntity gearbox) {
            if (!gearbox.hasSource()) return 0;
            speed *= ShaftDrive.gearboxModifier(gearbox.getSourceFacing(), towardsDrive);
        }
        return Float.isFinite(speed) ? KineticBlockEntity.convertToDirection(speed, towardsDrive) : 0;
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
