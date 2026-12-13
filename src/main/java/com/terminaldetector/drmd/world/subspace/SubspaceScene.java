package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.portal.mirror.MirrorBlock;
import com.terminaldetector.drmd.world.portal.mirror.MirrorEdges;
import net.minecraft.util.math.Direction;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

import java.util.List;

/** Author placement in an empty pocket of the same Overworld. No global tickets or terrain replacement. */
final class SubspaceScene {
    private SubspaceScene() {}
    static final int WIDTH=37, HEIGHT=27, VOLUME=WIDTH*HEIGHT*52;
    private static final int INSPECT=2048, PLACE=128;

    static boolean loaded(ServerWorld world,BlockPos origin) {
        var a=origin.add(-19,-13,-4);
        var b=origin.add(19,15,49);
        if(world.isOutOfHeightLimit(a)||world.isOutOfHeightLimit(b)
                ||!world.getWorldBorder().contains(a)||!world.getWorldBorder().contains(b)) return false;
        var access=WorldAccess.of(world);
        for(int x=a.getX()>>4;x<=b.getX()>>4;x++)
            for(int z=a.getZ()>>4;z<=b.getZ()>>4;z++)
                for(int y=a.getY()>>4;y<=b.getY()>>4;y++)
                    if(!access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
        return true;
    }

    static Box bounds(BlockPos origin) {
        return new Box(origin.add(-18,-12,-3)).union(new Box(origin.add(18,14,48)));
    }

    static boolean separate(BlockPos entry,BlockPos exit) {
        return !new Box(exit.add(-19,-13,-4)).union(new Box(exit.add(19,15,49))).intersects(new Box(entry).expand(3));
    }

    /** Scan the whole volume, including the air lanes, before the very first edit. */
    static int inspect(ServerWorld world, BlockPos origin,int cursor) {
        var pos=new BlockPos.Mutable();
        int end=Math.min(cursor+INSPECT,VOLUME);
        for(int i=cursor;i<end;i++){
            pos.set(origin.getX()+i%WIDTH-18,origin.getY()+i/WIDTH%HEIGHT-12,origin.getZ()+i/(WIDTH*HEIGHT)-3);
            if(!world.getBlockState(pos).isAir()) return -1;
        }
        return end;
    }

    static BlockState material(SubspaceLayout.Kind kind) {
        return switch(kind){
            case FRAME -> ModBlocks.SUBSPACE_FRAME.getDefaultState();
            case DARK -> ModBlocks.SUBSPACE_DARK.getDefaultState();
            case GLASS -> ModBlocks.SUBSPACE_GLASS.getDefaultState();
            case CYAN -> ModBlocks.SUBSPACE_CYAN.getDefaultState();
            case VIOLET -> ModBlocks.SUBSPACE_VIOLET.getDefaultState();
            case GOLD -> ModBlocks.SUBSPACE_GOLD.getDefaultState();
            case LIGHT -> ModBlocks.SUBSPACE_LIGHT.getDefaultState();
            case ENERGY -> ModBlocks.SUBSPACE_ENERGY.getDefaultState();
            case VAULT -> ModBlocks.SUBSPACE_VAULT.getDefaultState();
            case CACHE -> ModBlocks.SUBSPACE_CACHE.getDefaultState();
            case MIRROR_EAST -> ModWorldBlocks.MIRROR.getDefaultState().with(MirrorBlock.FACING,Direction.EAST);
            case MIRROR_WEST -> ModWorldBlocks.MIRROR.getDefaultState().with(MirrorBlock.FACING,Direction.WEST);
            case MIRROR_NORTH -> ModWorldBlocks.MIRROR.getDefaultState().with(MirrorBlock.FACING,Direction.NORTH);
        };
    }

    // A Sol 20 barrel can contain player cargo, a lock or an active viewer.
    // No block entity, hole, filled passage or different material is touched.
    private static BlockState legacy(SubspaceLayout.Kind kind) {
        return switch(kind){
            case FRAME -> Blocks.POLISHED_BLACKSTONE.getDefaultState();
            case DARK -> Blocks.BLACK_CONCRETE.getDefaultState();
            case GLASS -> Blocks.BLUE_STAINED_GLASS.getDefaultState();
            case VIOLET -> Blocks.PURPLE_CONCRETE.getDefaultState();
            case CYAN -> Blocks.CYAN_CONCRETE.getDefaultState();
            case LIGHT -> Blocks.SEA_LANTERN.getDefaultState();
            case GOLD -> Blocks.YELLOW_CONCRETE.getDefaultState();
            case ENERGY,VAULT,CACHE,MIRROR_NORTH,MIRROR_WEST,MIRROR_EAST -> null;
        };
    }

    static int resurface(ServerWorld world,BlockPos origin,int cursor){
        var plan=SubspaceLayout.legacyCells();
        int end=Math.min(cursor+PLACE,plan.size());
        for(int i=cursor;i<end;i++){
            var cell=plan.get(i);
            var previous=legacy(cell.kind());
            if(previous==null)continue;
            var pos=origin.add(cell.x(),cell.y(),cell.z());
            if(world.getBlockState(pos)!=previous || world.getBlockEntity(pos)!=null)continue;
            var next=material(cell.kind());
            if(!world.setBlockState(pos,next,Block.NOTIFY_LISTENERS|Block.FORCE_STATE)
                    && world.getBlockState(pos)==previous)return i;
        }
        return end;
    }

    /** Each saved cursor covers only finished writes. An interruption must never refill a cache. */
    static int place(ServerWorld world,BlockPos origin,int cursor,List<SubspaceLayout.Cell> plan,boolean cubeWalls) {
        int end=Math.min(cursor+PLACE,plan.size());
        var scene=bounds(origin);
        var actors=BodySpatialIndex.otherEntities(world,null,scene,e->!e.isRemoved() && !e.isSpectator());
        for(int i=cursor;i<end;i++){
            var cell=plan.get(i);
            var pos=origin.add(cell.x(),cell.y(),cell.z());
            BlockState next=material(cell.kind());
            var old=world.getBlockState(pos);
            if(cubeWalls && cell.kind().mirror()) {
                next=(cell.kind()==SubspaceLayout.Kind.MIRROR_NORTH
                        ?ModWorldBlocks.MIRROR_PRISM:ModWorldBlocks.MIRROR_CUBE).getDefaultState();
            } else if(cell.kind().mirror()) {
                // The frame properties change as neighbours arrive. On resume a joined
                // pane is already complete even when its initial frame no longer matches.
                if(MirrorEdges.joins(old,next))continue;
                next=MirrorEdges.update(next,world,pos);
            }
            if(old.equals(next)) continue;
            if(!old.isAir())return i;
            for(var actor:actors) if(actor.getBoundingBox().intersects(new Box(pos))) return i;
            if(!world.setBlockState(pos,next,Block.NOTIFY_LISTENERS))return i;
            if(cell.kind()==SubspaceLayout.Kind.CACHE && world.getBlockEntity(pos) instanceof Inventory cache){
                cache.setStack(10,new ItemStack(ModItems.ENERGY_CELL,2));
                cache.setStack(13,new ItemStack(Items.COPPER_INGOT,4));
                cache.setStack(16,new ItemStack(ModItems.ALLOY_PLATE,3));
                cache.markDirty();
            }
        }
        return end;
    }
}
