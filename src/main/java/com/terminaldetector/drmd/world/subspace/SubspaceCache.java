package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.entity.ModBlockEntities;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.LockableContainerBlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Shared cargo bay. No client screen, ticker or loot regeneration on reopen. */
public final class SubspaceCache extends Block implements BlockEntityProvider {
    public SubspaceCache(Settings settings) {super(settings);}
    @Override public BlockEntity createBlockEntity(BlockPos pos,BlockState state) {return new Storage(pos,state);}

    @Override protected ActionResult onUse(BlockState state,World world,BlockPos pos,PlayerEntity player,BlockHitResult hit) {
        if(!world.isClient && world.getBlockEntity(pos) instanceof Storage box)player.openHandledScreen(box);
        return ActionResult.success(world.isClient);
    }

    @Override protected void onStateReplaced(BlockState state,World world,BlockPos pos,BlockState next,boolean moved) {
        if(!world.isClient && !next.isOf(this) && world.getBlockEntity(pos) instanceof Storage box) {
            ItemScatterer.spawn(world,pos,box);
            world.updateComparators(pos,this);
        }
        super.onStateReplaced(state,world,pos,next,moved);
    }

    @Override protected boolean hasComparatorOutput(BlockState state) {return true;}
    @Override protected int getComparatorOutput(BlockState state,World world,BlockPos pos) {
        return ScreenHandler.calculateComparatorOutput(world.getBlockEntity(pos));
    }

    public static final class Storage extends LockableContainerBlockEntity {
        private DefaultedList<ItemStack> stacks=DefaultedList.ofSize(27,ItemStack.EMPTY);
        public Storage(BlockPos pos,BlockState state) {super(ModBlockEntities.SUBSPACE_CACHE,pos,state);}
        @Override public int size(){return 27;}
        @Override protected Text getContainerName(){return Text.translatable("block.drmd.subspace_cache");}
        @Override protected DefaultedList<ItemStack> getHeldStacks(){return stacks;}
        @Override protected void setHeldStacks(DefaultedList<ItemStack> stacks){this.stacks=stacks;}
        @Override protected ScreenHandler createScreenHandler(int id,PlayerInventory inv){
            return GenericContainerScreenHandler.createGeneric9x3(id,inv,this);
        }
        @Override protected void readNbt(NbtCompound tag,RegistryWrapper.WrapperLookup lookup){
            super.readNbt(tag,lookup);
            stacks=DefaultedList.ofSize(size(),ItemStack.EMPTY);
            Inventories.readNbt(tag,stacks,lookup);
        }
        @Override protected void writeNbt(NbtCompound tag,RegistryWrapper.WrapperLookup lookup){
            super.writeNbt(tag,lookup);
            Inventories.writeNbt(tag,stacks,lookup);
        }
    }
}
