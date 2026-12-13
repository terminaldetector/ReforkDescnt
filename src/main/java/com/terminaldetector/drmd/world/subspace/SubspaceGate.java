package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

/** A fixed pair of native, same-world panels. Travel and clearance remain owned by PortalTravel. */
public final class SubspaceGate {
    private SubspaceGate() {}

    private static Box window(BlockPos at) { return new Box(at).expand(2,2,1); }

    /** Require the full 5x5 opening and both adjacent slices, even across a cubic section boundary. */
    private static boolean clear(ServerWorld world, BlockPos at, boolean staged) {
        var access = WorldAccess.of(world);
        for (var pos : BlockPos.iterate(at.add(-2,-2,-1),at.add(2,2,1))) {
            if (staged && pos.equals(at)) continue;
            if (!world.getWorldBorder().contains(pos)) return false;
            var state = access.readIfLoaded(pos).orElse(null);
            if (state == null || !state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
            if (pos.equals(at) && !(state.isOf(Blocks.AIR) || state.isOf(Blocks.CAVE_AIR) || state.isOf(Blocks.VOID_AIR)))
                return false;
        }
        var bounds = window(at);
        return BodySpatialIndex.otherEntities(world,null,bounds,e -> !e.isRemoved()).isEmpty();
    }

    public static boolean ready(ServerWorld world, BlockPos entry, BlockPos exit) {
        return world != null && entry != null && exit != null && world.getServer().isOnThread()
                && !window(entry).intersects(window(exit))
                && clear(world,entry,false) && clear(world,exit,false);
    }

    /** No listener notification until both block entities exist and both links can be read back. */
    public static boolean install(ServerWorld world, BlockPos entry, BlockPos exit) {
        if (!ready(world,entry,exit)) return false;
        var a = new End(world,entry,Direction.NORTH);
        var b = new End(world,exit,Direction.SOUTH);
        boolean committed = false;
        try {
            if (!a.stage() || !b.stage() || !a.intact() || !b.intact()) return false;
            a.panel.setLink(null,b.at,world.getRegistryKey());
            b.panel.setLink(null,a.at,world.getRegistryKey());
            committed = a.linkedTo(b) && b.linkedTo(a) && clear(world,a.at,true) && clear(world,b.at,true);
        } catch (RuntimeException error) {
            DescentMod.LOGGER.error("Cannot install subspace panels at {} and {}",entry,exit,error);
        } finally {
            if (!committed) {
                try { b.undo(); }
                finally { a.undo(); }
            }
        }
        if (!committed) return false;
        a.publish();
        b.publish();
        return true;
    }

    private static final class End {
        final ServerWorld world;
        final BlockPos at;
        final BlockState before, state;
        PortalPanelBlockEntity panel;
        boolean attempted;

        End(ServerWorld world, BlockPos at, Direction facing) {
            this.world = world;
            this.at = at.toImmutable();
            before = current();
            state = ModWorldBlocks.PORTAL_PANEL.getDefaultState()
                    .with(PortalPanelBlock.FACING,facing).with(PortalPanelBlock.LINKED,true);
        }

        BlockState current() { return WorldAccess.of(world).readIfLoaded(at).orElse(null); }

        boolean stage() {
            // Callbacks from the first edit must never turn the second edit into an overwrite.
            if (before == null || current() != before || world.getBlockEntity(at) != null) return false;
            attempted = true;
            boolean placed;
            try {
                placed = world.setBlockState(at,state,Block.FORCE_STATE);
            } finally {
                // A placement callback can throw after storage changed. Remember only an unowned, fresh panel.
                if (current() == state && world.getBlockEntity(at) instanceof PortalPanelBlockEntity created
                        && created.projectorOwner() == null && !created.isLinked() && created.getAttachedEntityId() == null)
                    panel = created;
            }
            return placed && panel != null;
        }

        boolean intact() {
            return current() == state && world.getBlockEntity(at) == panel && !panel.isRemoved();
        }

        boolean linkedTo(End other) {
            return intact() && panel.isLinked() && other.at.equals(panel.getLinkPartnerPos())
                    && world.getRegistryKey().equals(panel.getLinkPartnerDim());
        }

        void undo() {
            try {
                if (!attempted || current() != state) return;
                var actual = world.getBlockEntity(at);
                if (actual != null && actual != panel) return;
                // Do not invoke the ordinary partner-removal path while rolling back this pair.
                if (panel != null && panel.isLinked()) panel.clearLink();
                if (!world.setBlockState(at,before,Block.FORCE_STATE) && current() != before)
                    DescentMod.LOGGER.error("Subspace panel rollback failed at {}",at);
            } catch (RuntimeException error) {
                DescentMod.LOGGER.error("Subspace panel rollback failed at {}",at,error);
            }
        }

        void publish() {
            try {
                world.updateListeners(at,before,state,Block.NOTIFY_LISTENERS);
                world.getChunkManager().markForUpdate(at);
            } catch (RuntimeException error) {
                // The pair is already committed. A listener failure must not tear down the surrounding build.
                DescentMod.LOGGER.error("Committed subspace panel notification failed at {}",at,error);
            }
        }
    }
}
