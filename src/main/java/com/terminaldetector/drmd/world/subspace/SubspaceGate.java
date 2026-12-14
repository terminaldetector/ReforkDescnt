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

import java.util.UUID;

/** A fixed pair of native, same-world panels. Travel and clearance remain owned by PortalTravel. */
public final class SubspaceGate {
    private SubspaceGate() {}

    private static Box window(BlockPos at) { return new Box(at).expand(2,2,1); }

    enum Status { OPEN, COLD, BROKEN }

    // A cold partner may still be warming via PortalExitInterest. Never request a chunk here.
    static Status inspect(ServerWorld world, BlockPos entry, BlockPos exit, UUID key) {
        var a=inspect(world,entry,exit,Direction.NORTH,key);
        var b=inspect(world,exit,entry,Direction.SOUTH,key);
        if(a==Status.BROKEN || b==Status.BROKEN)return Status.BROKEN;
        return a==Status.OPEN && b==Status.OPEN ? Status.OPEN : Status.COLD;
    }

    static Status inspect(ServerWorld world, BlockPos at, BlockPos far, Direction side, UUID key) {
        var state=WorldAccess.of(world).readIfLoaded(at).orElse(null);
        if(state==null)return Status.COLD;
        return state.isOf(ModWorldBlocks.PORTAL_PANEL) && state.get(PortalPanelBlock.LINKED)
                && state.get(PortalPanelBlock.CHANNEL)==0 && state.get(PortalPanelBlock.FACING)==side
                && world.getBlockEntity(at) instanceof PortalPanelBlockEntity panel
                && !panel.isRemoved() && panel.projectorOwner()==null && panel.getAttachedEntityId()==null
                && (key==null || panel.belongsToExpedition(key))
                && panel.isLinked() && far.equals(panel.getLinkPartnerPos())
                && world.getRegistryKey().equals(panel.getLinkPartnerDim()) ? Status.OPEN : Status.BROKEN;
    }

    /** The scene and chunk saves may straddle the LINK tick. Unmarked legacy pairs
     * can still travel, but a missing panel is never inferred from position alone. */
    static boolean resume(ServerWorld world, BlockPos entry, BlockPos exit, UUID key) {
        return key!=null && (inspect(world,entry,exit,key)==Status.OPEN || install(world,entry,exit,key));
    }

    record Repair(BlockPos entry,BlockPos exit,UUID key,BlockPos retained) {
        BlockPos missing(){return retained.equals(entry)?exit:entry;}
        Direction retainedFace(){return retained.equals(entry)?Direction.NORTH:Direction.SOUTH;}
    }

    /** Require exactly one original surviving anchor. Both openings must still be empty. */
    static Repair preview(ServerWorld world, BlockPos entry, BlockPos exit, UUID key){
        if(key==null || !world.getServer().isOnThread() || window(entry).intersects(window(exit)))return null;
        var access=WorldAccess.of(world);
        var a=access.readIfLoaded(entry).orElse(null);
        var b=access.readIfLoaded(exit).orElse(null);
        if(a==null || b==null || a.isAir()==b.isAir())return null;
        var repair=new Repair(entry,exit,key,a.isAir()?exit:entry);
        return survivor(world,repair)!=null && world.getBlockEntity(repair.missing())==null
                && clear(world,repair.retained,true) && clear(world,repair.missing(),false)?repair:null;
    }

    private static PortalPanelBlockEntity survivor(ServerWorld world,Repair request){
        var at=request.retained;
        var state=WorldAccess.of(world).readIfLoaded(at).orElse(null);
        if(state==null || !state.isOf(ModWorldBlocks.PORTAL_PANEL) || state.get(PortalPanelBlock.CHANNEL)!=0
                || state.get(PortalPanelBlock.FACING)!=request.retainedFace()
                || !(world.getBlockEntity(at) instanceof PortalPanelBlockEntity panel)
                || panel.isRemoved() || !panel.belongsToExpedition(request.key)
                || panel.getAttachedEntityId()!=null || panel.projectorOwner()!=null)return null;
        // If its partner was unloaded at removal time, the survivor still points to that exact anchor.
        if(panel.isLinked())return request.missing().equals(panel.getLinkPartnerPos())
                && world.getRegistryKey().equals(panel.getLinkPartnerDim())?panel:null;
        return panel.getLinkPartnerPos()==null && panel.getLinkPartnerDim()==null?panel:null;
    }

    /** The repair action changes one air cell and at most the original panel's linked flag.
     * Recheck the reservation and panel identity after placement callbacks. */
    static boolean restore(ServerWorld world,Repair request){
        if(request==null || !request.equals(preview(world,request.entry,request.exit,request.key)))return false;
        var kept=new End(world,request.retained,request.retainedFace());
        var fresh=new End(world,request.missing(),request.retainedFace().getOpposite());
        kept.panel=survivor(world,request);
        if(kept.panel==null)return false;
        boolean linked=kept.panel.isLinked(), committed=false, touched=false;
        try{
            if(!fresh.stage() || !fresh.intact() || kept.current()!=kept.before
                    || survivor(world,request)!=kept.panel || kept.panel.isLinked()!=linked)return false;
            fresh.panel.linkExpedition(request.key,kept.at);
            touched=true;
            if(!linked)kept.panel.linkExpedition(request.key,fresh.at);
            if(kept.before!=kept.state && !world.setBlockState(kept.at,kept.state,Block.FORCE_STATE))return false;
            committed=kept.linkedTo(fresh) && fresh.linkedTo(kept)
                    && inspect(world,request.entry,request.exit,request.key)==Status.OPEN
                    && clear(world,kept.at,true) && clear(world,fresh.at,true);
        }catch(RuntimeException error){
            DescentMod.LOGGER.error("Subspace panel repair failed at {}",fresh.at,error);
        }finally{
            if(!committed){
                fresh.undo(request.key);
                try{
                    if(touched && survivor(world,request)==kept.panel){
                        if(!linked)kept.panel.clearLink();
                        if(kept.before!=kept.state && kept.current()==kept.state)
                            world.setBlockState(kept.at,kept.before,Block.FORCE_STATE);
                    }
                }catch(RuntimeException error){
                    DescentMod.LOGGER.error("Subspace survivor rollback failed at {}",kept.at,error);
                }
            }
        }
        if(!committed)return false;
        fresh.publish();
        kept.publish();
        return true;
    }

    /** Require the full 5x5 opening and both adjacent slices, even across a cubic section boundary. */
    private static boolean clear(ServerWorld world, BlockPos at, boolean staged) {
        var access = WorldAccess.of(world);
        for (var pos : BlockPos.iterate(at.add(-2,-2,-1),at.add(2,2,1))) {
            if (!world.getWorldBorder().contains(pos)) return false;
            if (staged && pos.equals(at)) continue;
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
        return install(world,entry,exit,UUID.randomUUID());
    }

    private static boolean install(ServerWorld world, BlockPos entry, BlockPos exit,UUID key) {
        if (key==null || !ready(world,entry,exit)) return false;
        var a = new End(world,entry,Direction.NORTH);
        var b = new End(world,exit,Direction.SOUTH);
        boolean committed = false;
        try {
            if (!a.stage() || !b.stage() || !a.intact() || !b.intact()) return false;
            a.panel.linkExpedition(key,b.at);
            b.panel.linkExpedition(key,a.at);
            committed = a.linkedTo(b) && b.linkedTo(a) && clear(world,a.at,true) && clear(world,b.at,true);
        } catch (RuntimeException error) {
            DescentMod.LOGGER.error("Cannot install subspace panels at {} and {}",entry,exit,error);
        } finally {
            if (!committed) {
                try { b.undo(key); }
                finally { a.undo(key); }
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

        void undo(UUID key) {
            try {
                if (!attempted || current() != state) return;
                var actual = world.getBlockEntity(at);
                if (actual != null && actual != panel) return;
                if(panel!=null && (panel.projectorOwner()!=null || panel.getAttachedEntityId()!=null
                        || panel.isLinked() && !panel.belongsToExpedition(key)))return;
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
