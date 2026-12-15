package com.terminaldetector.drmd.world.reactor;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;

import static com.terminaldetector.drmd.world.reactor.ReactorCycle.*;

/** A sparse work queue per moving grid. Intact cores never poll their hull.
 * Rebuild from the ordinary palette on load, split, transfer and rollback. */
public final class BodyReactors {
    private final LinkedHashSet<BlockPos> dirty=new LinkedHashSet<>();
    private final LinkedHashMap<BlockPos,Long> alarms=new LinkedHashMap<>();

    public void reset() {
        dirty.clear();
        alarms.clear();
    }

    public void loaded(BlockPos pos,BlockState state,long now) {
        if (!(state.getBlock() instanceof ReactorCoreBlock)) return;
        if (state.get(ReactorCoreBlock.STAGE)==CRITICAL) alarms.put(pos,now+PULSE_TICKS);
        else if (state.get(ReactorCoreBlock.STAGE)!=SPENT) dirty.add(pos);
    }

    public void changed(BlockBodyEntity body,BlockPos pos,BlockState old,BlockState state) {
        if (old.getBlock() instanceof ReactorCoreBlock || state.getBlock() instanceof ReactorCoreBlock) {
            alarms.remove(pos);
            dirty.remove(pos);
            loaded(pos,state,body.getWorld().getTime());
        }
        if (old.getBlock()==state.getBlock()) return;
        for (var direction : Direction.values()) {
            for (int i=1;i<=2;i++) {
                var near=pos.offset(direction,i);
                if (ReactorCoreBlock.powered(body.getLocalBlock(near))) dirty.add(near);
            }
        }
    }

    public void tick(BlockBodyEntity body, ServerWorld world) {
        if (dirty.isEmpty() && alarms.isEmpty()) return;
        long now=world.getTime();
        // Insertion order is deadline order. The edit callback rearms a
        // critical core only after the ordinary material transaction commits.
        while (dirty.size()<64 && !alarms.isEmpty() && alarms.firstEntry().getValue()<=now)
            dirty.add(alarms.pollFirstEntry().getKey());
        if (dirty.isEmpty()) return;
        var edits=new LinkedHashMap<BlockPos,BlockState>();
        BlockPos cue=null;
        ReactorCycle first=null, last=null;
        for (int i=0;i<64 && !dirty.isEmpty();i++) {
            var pos=dirty.removeFirst();
            var state=body.getLocalBlock(pos);
            if (!(state.getBlock() instanceof ReactorCoreBlock)) continue;
            var old=ReactorCoreBlock.cycle(state);
            var next=old.advance(ReactorPartBlock.layout(pos,body::getLocalBlock));
            if (old.equals(next)) continue;
            edits.put(pos,ReactorCoreBlock.withCycle(state,next));
            if (cue==null && (old.stage()==CRITICAL || next.stage()==CRITICAL)) {
                cue=pos;
                first=old;
                last=next;
            }
        }
        if (edits.isEmpty()) return;
        if (!body.setLocalBlocks(edits)) {
            dirty.addAll(edits.keySet());
            return;
        }
        if (cue!=null) ReactorCoreBlock.announce(world,body.localToWorld(Vec3d.ofCenter(cue)),first,last);
    }
}
