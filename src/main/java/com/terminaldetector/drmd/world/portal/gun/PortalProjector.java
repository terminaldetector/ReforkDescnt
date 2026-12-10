package com.terminaldetector.drmd.world.portal.gun;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.*;
import com.terminaldetector.drmd.world.portal.mirror.*;
import net.minecraft.block.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;
import java.util.*;

/** Portable client of the existing native panel engine and atomic WorldAccess edits. */
public final class PortalProjector {
    public enum Result { PLACED,CLEARED,NO_SURFACE,INVALID_SURFACE,BLOCKED,UNAVAILABLE,DENIED,FLUID,CONFLICT,FULL }
    public record LegacyPlacement(Result result, BlockPos anchor) {}
    public static final int RANGE=48,COOLDOWN=6;
    private PortalProjector() {}
    private record End(BlockPos pos,ServerBlockEdits.Cell cell) {}

    public static Result fire(ServerPlayerEntity player,int slot) {
        return fire(player,slot,com.terminaldetector.drmd.weapon.core.WeaponCore.aimDir(player));
    }
    public static Result fire(ServerPlayerEntity player,int slot,Vec3d direction) {
        if(slot<1 || slot>2)return Result.DENIED;
        Vec3d from=player.getEyePos();
        var ray=PortalGunRay.trace(player,from,direction);
        return ray.hit()!=null?place(player,slot,ray.hit()):ray.unavailable()?Result.UNAVAILABLE:Result.NO_SURFACE;
    }

    public static Result place(ServerPlayerEntity player,int slot,BlockHitResult hit) {
        var world=player.getServerWorld();
        if(slot<1 || slot>2 || !world.getServer().isOnThread())return Result.DENIED;
        var state=PortalGunState.get(world);UUID owner=player.getUuid();
        if(!state.hasCapacity(owner))return Result.FULL;
        var pair=state.pair(owner);var access=WorldAccess.of(world);
        // Validate loaded old endpoints before changing anything, including persistent pair state.
        for(BlockPos pos:new BlockPos[]{pair.blue(),pair.orange()})if(pos!=null) {
            if(access.snapshotIfLoaded(pos).isEmpty())return Result.UNAVAILABLE;
            if(!PortalPlacementPolicy.allowed(player,pos))return Result.DENIED;
        }
        End old=owned(world,pair.at(slot),owner,slot),other=owned(world,pair.at(3-slot),owner,3-slot);
        var assessment=PortalPlacementPolicy.assess(player,hit,old==null?null:old.pos());
        if(assessment.failure()!=null)return failure(assessment.failure());
        var plan=assessment.plan();
        BlockPos target=plan.anchor();
        var edits=new ArrayList<>(plan.clearing());
        edits.add(new ServerBlockEdits.Edit(target,plan.expected(),panel(world,target,plan.facing(),owner,slot,other==null?null:other.pos())));
        if(old!=null && !old.pos().equals(target))edits.add(new ServerBlockEdits.Edit(old.pos(),old.cell(),new ServerBlockEdits.Cell(Blocks.AIR.getDefaultState(),null)));
        if(other!=null)edits.add(new ServerBlockEdits.Edit(other.pos(),other.cell(),panel(world,other.pos(),other.cell().state().get(PortalPanelBlock.FACING),owner,3-slot,target)));
        var commit=ServerBlockEdits.commitPortalPlacement(player,target,edits,plan.aperture(),true);
        if(!commit.committed())return failure(commit);
        state.put(owner,slot==1?new PortalGunState.Pair(target,other==null?null:other.pos()):new PortalGunState.Pair(other==null?null:other.pos(),target));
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
        var edits=new ArrayList<ServerBlockEdits.Edit>();
        for(int slot=1;slot<=2;slot++) {
            var pos=pair.at(slot);if(pos==null)continue;
            if(WorldAccess.of(world).snapshotIfLoaded(pos).isEmpty())return Result.UNAVAILABLE;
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
