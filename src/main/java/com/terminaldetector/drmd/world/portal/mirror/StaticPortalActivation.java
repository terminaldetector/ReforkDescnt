package com.terminaldetector.drmd.world.portal.mirror;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.build.PlacementTransaction;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.portal.gun.PortalPlacementPolicy;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.Map;
import java.util.WeakHashMap;

import static com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.*;

/** Two ordinary block interactions. Never hold a player, a chunk or a panel alive between clicks. */
final class StaticPortalActivation {
    private record Selection(RegistryKey<World> dimension, PortalNetwork.Node node) {}
    private static final Map<ServerPlayerEntity, Selection> SELECTIONS = new WeakHashMap<>();

    private StaticPortalActivation() {}

    static void cancel(ServerPlayerEntity player) { SELECTIONS.remove(player); }

    static void use(ServerWorld world, ServerPlayerEntity player, BlockPos pos, BlockHitResult hit) {
        if (!world.getServer().isOnThread() || player.getServerWorld() != world) return;
        PortalTileLink.cancel(player);
        var first = SELECTIONS.remove(player);
        String message;
        try {
            message = interact(world, player, pos.toImmutable(), hit, first);
        } catch (RuntimeException failure) {
            DescentMod.LOGGER.error("Static portal interaction failed at {}", pos, failure);
            message = "failed";
        }
        player.sendMessage(Text.translatable("message.drmd.portal.manual." + message), true);
    }

    private static String interact(ServerWorld world, ServerPlayerEntity player, BlockPos pos,
                                   BlockHitResult hit, Selection first) {
        if (player.isSneaking()) {
            PortalRouterBlock.cancel(player);
            return "cancelled";
        }
        if (!hitAllowed(world, player, pos, hit)) return "denied";
        var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if (state == null || !(state.getBlock() instanceof PortalPanelBlock) || state.get(CHANNEL) != 0
                || !(world.getBlockEntity(pos) instanceof PortalPanelBlockEntity panel)
                || !panel.ordinaryPanel()) return "reserved";
        if (state.get(LINKED) || panel.isLinked() || panel.getLinkPartnerPos() != null
                || panel.getLinkPartnerDim() != null) return "busy";

        if (first != null && !world.getRegistryKey().equals(first.dimension)) return "stale";
        var node = PortalNetwork.Node.capture(panel, state);
        if (!allowed(player, node.bounds())) return "denied";
        if (first == null || first.node.pos().equals(pos)) {
            SELECTIONS.put(player, new Selection(world.getRegistryKey(), node));
            return "selected";
        }
        if (first.node.tile() != node.tile()) return "size";
        if (first.node.bounds().intersects(node.bounds())) return "overlap";
        var network = PortalNetwork.get(world);
        if (!network.switchPair(player, null, first.node, node)) return "stale";
        world.playSound(null, pos, SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.BLOCKS, .8f, 1.1f);
        return "activated";
    }

    static boolean hitAllowed(ServerWorld world, ServerPlayerEntity player, BlockPos pos, BlockHitResult hit) {
        if (player.getServerWorld() != world || !PortalPlacementPolicy.allowed(player, pos)
                || !player.canInteractWithBlockAt(pos, 0) || !pos.equals(hit.getBlockPos())
                || hit.getType() != HitResult.Type.BLOCK) return false;
        // A thin panel's actual face can be exactly on a block boundary. Trace a little past it
        // using the outline (including transparent panels), without loading any intervening cube.
        var eye = player.getEyePos();
        var ray = hit.getPos().subtract(eye);
        var end = hit.getPos().add(ray.normalize().multiply(.01));
        if (ray.length() > player.getBlockInteractionRange() + .05 || !WorldEditSafety.loadedSegment(world, eye, end))
            return false;
        var actual = world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, player));
        return actual.getType() == HitResult.Type.BLOCK && pos.equals(actual.getBlockPos());
    }

    static boolean allowed(ServerPlayerEntity player, Box aperture) {
        return allowed(player, aperture, true);
    }

    static boolean allowed(ServerPlayerEntity player, Box aperture, boolean requireLoaded) {
        var world = player.getServerWorld();
        var access = WorldAccess.of(world);
        for (var cell : BlockPos.iterate(MathHelper.floor(aperture.minX), MathHelper.floor(aperture.minY),
                MathHelper.floor(aperture.minZ), MathHelper.ceil(aperture.maxX) - 1,
                MathHelper.ceil(aperture.maxY) - 1, MathHelper.ceil(aperture.maxZ) - 1)) {
            if ((requireLoaded && access.readIfLoaded(cell).isEmpty()) || !PortalPlacementPolicy.allowed(player, cell)
                    || !player.canModifyAt(world, cell)) return false;
        }
        return true;
    }

    /** The transaction owns just the reciprocal links and their visible flags. Identity checks
     * protect same-position replacements, even if a callback fires during the second edit. */
    record End(BlockPos pos, BlockState before, PortalPanelBlockEntity panel, BlockPos partner) {
        BlockState after() { return before.with(LINKED, true); }
        PlacementTransaction.Change<End, Boolean> change() {
            return new PlacementTransaction.Change<>(this, false, true);
        }

        BlockState current(ServerWorld world) {
            var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
            return (state == before || state == after()) && panel != null && panel.ordinaryPanel() && !panel.networkLinked()
                    && world.getBlockEntity(pos) == panel ? state : null;
        }

        boolean linkedToPartner(ServerWorld world) {
            return panel.isLinked() && partner.equals(panel.getLinkPartnerPos())
                    && world.getRegistryKey().equals(panel.getLinkPartnerDim());
        }

        // Null denotes a conflicting or partially written endpoint.
        Boolean read(ServerWorld world) {
            var state = current(world);
            if (state == before && !panel.isLinked() && panel.getLinkPartnerPos() == null
                    && panel.getLinkPartnerDim() == null) return false;
            if (state == after() && linkedToPartner(world)) return true;
            return null;
        }

        boolean write(ServerWorld world, boolean linked) {
            if (linked) {
                if (!Boolean.FALSE.equals(read(world))) return false;
                panel.setLink(null, partner, world.getRegistryKey());
                return world.setBlockState(pos, after(), Block.FORCE_STATE);
            }
            // Rollback also covers a failed flag write after setLink succeeded.
            var state = current(world);
            if (state == null || !linkedToPartner(world)) return false;
            panel.clearLink();
            return state == before || world.setBlockState(pos, before, Block.FORCE_STATE);
        }
    }
}
