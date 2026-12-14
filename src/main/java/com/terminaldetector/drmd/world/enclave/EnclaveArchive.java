package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.IntelSync;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/** Last actual archive reading per pilot. Lost structures do not erase an earlier eyewitness report. */
public final class EnclaveArchive {
    private static final String[] CLUES={"ruin_one","ruin_two","ruin_three","live_dock"};
    private final Map<UUID,List<IntelSync.Note>> records=new HashMap<>();

    List<IntelSync.Note> notes(UUID owner){return records.getOrDefault(owner,List.of());}

    public static void inspect(ServerPlayerEntity player,BlockPos archive,BlockPos ruin1,BlockPos ruin2,
                               BlockPos ruin3,BlockPos dock){
        var world=player.getServerWorld();
        if(!world.getServer().isOnThread() || !player.isAlive() || player.isSpectator())return;
        var memory=FactionMemory.of(world);
        var owner=player.getUuid();
        var positions=new BlockPos[]{ruin1,ruin2,ruin3,dock};
        var old=memory.archive.notes(owner);
        var list=new ArrayList<IntelSync.Note>();
        for(int i=0;i<positions.length;i++){
            var target=positions[i];
            String clue=CLUES[i];
            if(target!=null)list.add(note(clue,target,archive,world.getTime()));
            else for(var previous:old)if(previous.clue().equals(clue))list.add(previous);
        }
        if(list.isEmpty() || old.equals(list))return;
        memory.archive.records.put(owner,List.copyOf(list));
        memory.markDirty();
        IntelSync.send(player,EnclaveReport.view(memory,owner));
    }

    private static IntelSync.Note note(String clue,BlockPos pos,BlockPos origin,long now){
        return new IntelSync.Note(clue,pos,origin,"archive","archive",now);
    }

    NbtCompound write(){
        var result=new NbtCompound();
        records.forEach((id,notes)->{
            var report=new NbtCompound();
            for(var n:notes){
                var a=n.herald();
                var b=n.target();
                report.putIntArray(n.clue(),new int[]{a.getX(),a.getY(),a.getZ(),b.getX(),b.getY(),b.getZ()});
                report.putLong(n.clue()+"_time",n.tick());
            }
            result.put(id.toString(),report);
        });
        return result;
    }

    void read(NbtCompound result){
        for(var key:result.getKeys())try{
            UUID owner=UUID.fromString(key);
            var report=result.getCompound(key);
            var entries=new ArrayList<IntelSync.Note>();
            for(String clue:CLUES){
                var a=report.getIntArray(clue);
                if(a.length==6)entries.add(note(clue,new BlockPos(a[3],a[4],a[5]),
                        new BlockPos(a[0],a[1],a[2]),report.getLong(clue+"_time")));
            }
            if(!entries.isEmpty())records.put(owner,List.copyOf(entries));
        }catch(IllegalArgumentException ignored){/* isolate one corrupt pilot */}
    }
}
