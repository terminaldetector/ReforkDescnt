package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.portal.mirror.MirrorBlock;
import com.terminaldetector.drmd.world.portal.mirror.MirrorBlockEntity;
import com.terminaldetector.drmd.world.portal.mirror.MirrorCubeBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Optional personal survey of the three inward faces. Never advances the boss or vault ledger. */
final class SubspaceMirrorSurvey {
    static final int WEST=1, EAST=2, BACK=4;
    private static final int ALL=WEST|EAST|BACK;
    private final Map<UUID,Integer> walls=new HashMap<>();

    static int face(int x,int y,int z) {
        if(y< -2 || y>2)return 0;
        if(z>=26 && z<=30)return x==7?WEST:x==13?EAST:0;
        return z==31 && x>=8 && x<=12?BACK:0;
    }

    /** Use the actual ship heading during free flight. A solid or missing cell in
     * front of a mirror breaks the reading, including in an unloaded BCC cube. */
    static int aimedWall(ServerPlayerEntity player,BlockPos origin) {
        var eye=player.getEyePos();
        double x=eye.x-origin.getX(), y=eye.y-origin.getY(), z=eye.z-origin.getZ();
        if(x<8 || x>=13 || y< -2 || y>=3 || z<26 || z>=31)return 0;
        var data=DescentPlayerData.get(player);
        var aim=data.isEnabled()?data.shipForward(player):player.getRotationVec(1);
        if(!Double.isFinite(aim.lengthSquared()) || aim.lengthSquared()<.001)return 0;
        var end=eye.add(aim.normalize().multiply(Math.min(6,player.getBlockInteractionRange())));
        return BlockView.raycast(eye,end,WorldAccess.of(player.getServerWorld()),(access,pos)->{
            var state=access.readIfLoaded(pos).orElse(null);
            if(state==null)return Integer.valueOf(0);
            if(state.isAir())return null;
            int wall=face(pos.getX()-origin.getX(),pos.getY()-origin.getY(),pos.getZ()-origin.getZ());
            return wall!=0 && reflective(player.getServerWorld(),pos,state,wall)?wall:0;
        },ignored->0);
    }

    private static boolean reflective(net.minecraft.server.world.ServerWorld world, BlockPos pos,
                                      net.minecraft.block.BlockState state,int wall) {
        var side=wall==WEST?Direction.EAST:wall==EAST?Direction.WEST:Direction.NORTH;
        return (MirrorCubeBlock.reflects(state,side) || state.isOf(ModWorldBlocks.MIRROR)
                && state.get(MirrorBlock.FACING)==side)
                && world.getBlockEntity(pos) instanceof MirrorBlockEntity mirror && !mirror.isRemoved();
    }

    // Centre first. A hole in the middle does not retire a whole 5x5 wall.
    static int live(net.minecraft.server.world.ServerWorld world,BlockPos origin) {
        var access=WorldAccess.of(world);
        int live=0;
        for(int wall=WEST;wall<=BACK;wall<<=1) {
            for(int i=0;i<25;i++){
                int j=(12+i)%25;
                int lateral=j%5-2;
                BlockPos pos=origin.add(wall==WEST?7:wall==EAST?13:10+lateral,j/5-2,wall==BACK?31:28+lateral);
                var state=access.readIfLoaded(pos).orElse(null);
                if(state!=null && reflective(world,pos,state,wall)){live|=wall;break;}
            }
        }
        return live;
    }

    int scanned(UUID pilot){return walls.getOrDefault(pilot,0);}

    boolean record(UUID pilot,int wall) {
        if(wall!=WEST && wall!=EAST && wall!=BACK)throw new IllegalArgumentException("unknown mirror wall");
        int before=walls.getOrDefault(pilot,0);
        if((before&wall)!=0)return false;
        walls.put(pilot,before|wall);
        return true;
    }

    int count(UUID pilot) {return Integer.bitCount(walls.getOrDefault(pilot,0));}
    int phase(UUID pilot) {return count(pilot)*SubspacePhase.MAX/3;}

    NbtCompound write() {
        var result=new NbtCompound();
        walls.forEach((id,mask)->result.putByte(id.toString(),mask.byteValue()));
        return result;
    }

    void read(NbtCompound saved,Set<UUID> members) {
        walls.clear();
        // Existing membership bounds the work. An invalid cosmetic record
        // cannot prevent the rest of an expedition from being restored.
        if(saved.isEmpty())return;
        for(var id:members) {
            String key=id.toString();
            if(!saved.contains(key,NbtElement.BYTE_TYPE))continue;
            int mask=saved.getByte(key);
            if(mask>0 && (mask&~ALL)==0)walls.put(id,mask);
        }
    }
}
