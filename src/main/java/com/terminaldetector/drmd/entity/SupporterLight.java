package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallTorchBlock;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Helper-bot lighting uses the owner's existing supply and the normal item placement transaction. */
public final class SupporterLight {
    private static final Direction[] FACES={Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST};
    private SupporterLight(){}

    public static boolean place(ServerPlayerEntity owner, Vec3d near, boolean automatic) {
        var world=owner.getServerWorld();
        if(!world.getServer().isOnThread()||!owner.isAlive()||owner.isSpectator()||owner.isRemoved()
            ||!owner.getAbilities().allowModifyWorld||owner.isUsingItem()||!Double.isFinite(near.lengthSquared())
            ||world.captureBlockSnapshots||world.restoringBlockSnapshots)return false;

        var inventory=owner.getInventory();
        var hand=owner.getOffHandStack().isOf(Items.TORCH)?Hand.OFF_HAND:Hand.MAIN_HAND;
        int source=-1;
        if(!owner.getStackInHand(hand).isOf(Items.TORCH)){
            for(int i=0;i<inventory.main.size();i++)if(inventory.main.get(i).isOf(Items.TORCH)){source=i;break;}
            if(source<0)return false;
        }
        var torch=source<0?owner.getStackInHand(hand):inventory.main.get(source);
        var origin=BlockPos.ofFloored(near);
        if(!WorldEditSafety.neighbourhoodLoaded(world,origin)||world.isOutOfHeightLimit(origin)
            ||!world.getWorldBorder().contains(origin)
            ||automatic&&world.getLightLevel(origin,world.getAmbientDarkness())>7)return false;

        for(var cursor:BlockPos.iterateOutwards(origin,2,2,2)){
            var at=cursor.toImmutable();
            var centre=Vec3d.ofCenter(at);
            if(near.squaredDistanceTo(centre)>9||!owner.canInteractWithBlockAt(at,0)
                ||!WorldEditSafety.mayChange(world,at,owner)||!world.getBlockState(at).isAir()
                ||automatic&&world.getLightLevel(at,world.getAmbientDarkness())>7)continue;
            for(Direction face:FACES){
                var backing=at.offset(face.getOpposite());
                // mayChange(at) already admitted the neighbouring cube. Empty sky
                // should not pay for a visibility ray or a second residency check.
                if(world.isOutOfHeightLimit(backing)||world.getBlockState(backing).isReplaceable()
                    ||!WorldEditSafety.mayChange(world,backing,owner)||!owner.canPlaceOn(backing,face,torch))continue;
                var state=face==Direction.UP?Blocks.TORCH.getDefaultState():
                    Blocks.WALL_TORCH.getDefaultState().with(WallTorchBlock.FACING,face);
                if(!state.canPlaceAt(world,at))continue;
                if(!WorldEditSafety.loadedSegment(world,near,centre)
                    ||world.raycast(new RaycastContext(near,centre,RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE,owner)).getType()!=HitResult.Type.MISS)break;
                var location=centre.subtract(Vec3d.of(face.getVector()).multiply(.5));
                var hit=new BlockHitResult(location,face,backing,false);
                var placement=new ItemPlacementContext(owner,hand,torch,hit);
                if(!placement.getBlockPos().equals(at)||!placement.canPlace())continue;

                // Forge snapshots and restores the actual hand during a cancelled placement.
                // Lend a backpack stack to that slot just for the call. Swap back the resulting
                // stack, which can be a new instance after cancellation. Never decrement twice.
                int held=inventory.selectedSlot;
                if(source>=0)swap(inventory,held,source);
                try {
                    var context=new ItemUsageContext(owner,hand,hit);
                    if(!context.getStack().useOnBlock(context).isAccepted())return false;
                    var placed=world.getBlockState(at);
                    return placed.isOf(Blocks.TORCH)||placed.isOf(Blocks.WALL_TORCH);
                } finally {
                    if(source>=0)swap(inventory,held,source);
                    inventory.markDirty();
                }
            }
        }
        return false;
    }

    private static void swap(PlayerInventory inventory,int a,int b){
        var held=inventory.main.get(a);
        inventory.main.set(a,inventory.main.get(b));
        inventory.main.set(b,held);
    }
}
