package com.terminaldetector.drmd.world.portal.gun;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.*;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.portal.mirror.*;
import net.minecraft.block.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;
import java.util.*;

/** Portable client of the existing native panel engine and atomic WorldAccess edits. */
public final class PortalProjector {
    public enum Result { PLACED,CLEARED,IN_FLIGHT,NO_SURFACE,INVALID_SURFACE,BLOCKED,UNAVAILABLE,DENIED,FLUID,CONFLICT,FULL }
    public record LegacyPlacement(Result result, BlockPos anchor) {}
    public static final int RANGE=2048,COOLDOWN=6;
    private PortalProjector() {}
    private record End(BlockPos pos,ServerBlockEdits.Cell cell) {}

    public static Result fire(ServerPlayerEntity player,int slot) {
        return fire(player,slot,com.terminaldetector.drmd.weapon.core.WeaponCore.aimDir(player));
    }
    public static Result fire(ServerPlayerEntity player,int slot,Vec3d direction) {
        if(slot<1 || slot>2)return Result.DENIED;
        return PortalFlight.launch(player,slot,direction);
    }

    public static Result place(ServerPlayerEntity player,int slot,BlockHitResult hit) {
        var world=player.getServerWorld();
        if(slot<1 || slot>2 || !world.getServer().isOnThread())return Result.DENIED;
        var state=PortalGunState.get(world);UUID owner=player.getUuid();
        if(!state.hasCapacity(owner))return Result.FULL;
        var pair=state.pair(owner);
        // An unloaded endpoint is a reservation, not permission to load its chunk or
        // edit a foreign block. Reconcile deferred edits when the owner panel returns.
        End old=editable(world,pair.at(slot),owner,slot);
        End other=editable(world,pair.at(3-slot),owner,3-slot);
        BlockPos peer=pair.at(3-slot);
        if(peer!=null && other==null && available(world,peer))peer=null;
        var assessment=PortalPlacementPolicy.assess(player,hit,old==null?null:old.pos());
        if(assessment.failure()!=null)return failure(assessment.failure());
        var plan=assessment.plan();
        BlockPos target=plan.anchor();
        var edits=new ArrayList<>(plan.clearing());
        edits.add(new ServerBlockEdits.Edit(target,plan.expected(),panel(world,target,plan.facing(),owner,slot,peer)));
        if(old!=null && !old.pos().equals(target))edits.add(new ServerBlockEdits.Edit(old.pos(),old.cell(),new ServerBlockEdits.Cell(Blocks.AIR.getDefaultState(),null)));
        if(other!=null)edits.add(new ServerBlockEdits.Edit(other.pos(),other.cell(),panel(world,other.pos(),other.cell().state().get(PortalPanelBlock.FACING),owner,3-slot,target)));
        var commit=ServerBlockEdits.commitPortalPlacement(player,target,edits,plan.aperture(),true);
        if(!commit.committed())return failure(commit);
        state.put(owner,pair.with(slot,target).with(3-slot,peer));
        return Result.PLACED;
    }

    public static LegacyPlacement fireLegacy(ServerPlayerEntity player, Vec3d direction) {
        var ray=PortalGunRay.traceDirect(player,player.getEyePos(),direction);
        return ray.hit()!=null?placeLegacy(player,ray.hit()):new LegacyPlacement(ray.unavailable()?Result.UNAVAILABLE:Result.NO_SURFACE,null);
    }

    public static LegacyPlacement placeLegacy(ServerPlayerEntity player, BlockHitResult hit) {
        var assessment=PortalPlacementPolicy.assess(player,hit,null);
        if(assessment.failure()!=null)return new LegacyPlacement(failure(assessment.failure()),null);
        var plan=assessment.plan();
        var edits=new ArrayList<>(plan.clearing());
        var panel=ModWorldBlocks.PORTAL_PANEL.getDefaultState().with(PortalPanelBlock.FACING,plan.facing());
        edits.add(new ServerBlockEdits.Edit(plan.anchor(),plan.expected(),new ServerBlockEdits.Cell(panel,null)));
        var commit=ServerBlockEdits.commitPortalPlacement(player,plan.anchor(),edits,plan.aperture(),false);
        return commit.committed()?new LegacyPlacement(Result.PLACED,plan.anchor()):new LegacyPlacement(failure(commit),null);
    }

    private static Result failure(PortalPlacementPolicy.Failure failure) {
        return switch(failure) {
            case NO_SURFACE -> Result.NO_SURFACE;
            case UNLOADED -> Result.UNAVAILABLE;
            case PROTECTED -> Result.DENIED;
            case FLUID -> Result.FLUID;
            case OBSTRUCTED -> Result.BLOCKED;
            case UNSUPPORTED_SURFACE -> Result.INVALID_SURFACE;
        };
    }

    private static Result failure(ServerBlockEdits.Result commit) {
        return switch(commit.status()) {
            case UNAVAILABLE -> Result.UNAVAILABLE;
            case PROTECTED -> Result.DENIED;
            default -> Result.CONFLICT;
        };
    }

    public static Result clear(ServerPlayerEntity player) {
        if(!PortalPlacementPolicy.allowed(player,player.getBlockPos()))return Result.DENIED;
        var world=player.getServerWorld();var state=PortalGunState.get(world);var pair=state.pair(player.getUuid());
        PortalFlight.cancel(world,player.getUuid());
        var edits=new ArrayList<ServerBlockEdits.Edit>();
        for(int slot=1;slot<=2;slot++) {
            var pos=pair.at(slot);if(pos==null)continue;
            if(!available(world,pos))continue;
            if(!PortalPlacementPolicy.allowed(player,pos))return Result.DENIED;
            End end=owned(world,pos,player.getUuid(),slot);
            if(end!=null)edits.add(new ServerBlockEdits.Edit(pos,end.cell(),new ServerBlockEdits.Cell(Blocks.AIR.getDefaultState(),null)));
        }
        if(!edits.isEmpty()) {
            var commit=ServerBlockEdits.commitProjectorPair(world,edits,player.getUuid());
            if(!commit.committed())return failure(commit);
        }
        state.put(player.getUuid(),new PortalGunState.Pair(null,null));return Result.CLEARED;
    }

    private static boolean available(ServerWorld world,BlockPos pos) {
        return pos!=null && WorldEditSafety.neighbourhoodLoaded(world,pos)
            && WorldAccess.of(world).readIfLoaded(pos).isPresent();
    }

    private static End editable(ServerWorld world,BlockPos pos,UUID owner,int slot) {
        return available(world,pos)?owned(world,pos,owner,slot):null;
    }

    /** Called before publishing a source for travel. A FULL-only remote exit need
     * not tick, so repair its reverse link from the ticking end as well. */
    public static boolean reconcile(ServerWorld world,BlockPos pos,BlockState state,PortalPanelBlockEntity self) {
        UUID owner=self.projectorOwner();
        int slot=self.projectorSlot();
        if(owner==null || state.get(PortalPanelBlock.CHANNEL)!=slot)return false;
        var registry=PortalGunState.get(world);
        var pair=registry.pair(owner);
        if(!pos.equals(pair.at(slot))) {
            // This colour has moved or was cleared while its original cube was asleep.
            if(available(world,pos)) {
                End stale=owned(world,pos,owner,slot);
                if(stale!=null)ServerBlockEdits.commitProjectorPair(world,List.of(
                    new ServerBlockEdits.Edit(pos,stale.cell(),new ServerBlockEdits.Cell(Blocks.AIR.getDefaultState(),null))),owner);
            }
            return false;
        }
        BlockPos peer=pair.at(3-slot);
        if(peer!=null) {
            var remote=WorldAccess.of(world).readIfLoaded(peer);
            if(remote.isPresent()) {
                if(remote.get().isOf(ModWorldBlocks.PORTAL_PANEL)
                    && remote.get().get(PortalPanelBlock.CHANNEL)==3-slot
                    && world.getBlockEntity(peer) instanceof PortalPanelBlockEntity other
                    && other.ownedBy(owner,3-slot)) {
                    repair(world,peer,remote.get(),other,pos);
                } else if(available(world,peer)) {
                    registry.removed(owner,3-slot,peer);
                    peer=null;
                }
            }
        }
        repair(world,pos,state,self,peer);
        return peer!=null;
    }

    private static void repair(ServerWorld world,BlockPos pos,BlockState state,PortalPanelBlockEntity panel,BlockPos peer) {
        boolean linked=peer!=null;
        if(state.get(PortalPanelBlock.LINKED)==linked && panel.isLinked()==linked
            && Objects.equals(panel.getLinkPartnerPos(),peer)
            && (!linked || world.getRegistryKey().equals(panel.getLinkPartnerDim())))return;
        if(linked)panel.setLink(null,peer,world.getRegistryKey());
        else panel.clearLink();
        var next=state.with(PortalPanelBlock.LINKED,linked);
        if(state!=next)world.setBlockState(pos,next,Block.NOTIFY_LISTENERS);
        world.getChunkManager().markForUpdate(pos);
    }

    private static End owned(ServerWorld world,BlockPos pos,UUID owner,int slot) {
        if(pos==null)return null;
        var cell=WorldAccess.of(world).snapshotIfLoaded(pos);
        if(cell.isEmpty() || !cell.get().state().isOf(ModWorldBlocks.PORTAL_PANEL))return null;
        var data=cell.get().entityData();
        return data!=null && data.containsUuid("projectorOwner") && owner.equals(data.getUuid("projectorOwner"))
            && data.getInt("projectorSlot")==slot?new End(pos,cell.get()):null;
    }

    private static ServerBlockEdits.Cell panel(ServerWorld world,BlockPos pos,Direction facing,UUID owner,int slot,BlockPos partner) {
        var block=ModWorldBlocks.PORTAL_PANEL.getDefaultState().with(PortalPanelBlock.FACING,facing)
            .with(PortalPanelBlock.CHANNEL,slot).with(PortalPanelBlock.LINKED,partner!=null);
        var entity=new PortalPanelBlockEntity(pos,block);entity.claimProjector(owner,slot);
        if(partner!=null)entity.setLink(null,partner,world.getRegistryKey());
        return new ServerBlockEdits.Cell(block,entity.createNbtWithIdentifyingData(world.getRegistryManager()));
    }
}
