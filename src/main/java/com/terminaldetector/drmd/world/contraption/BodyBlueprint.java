package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.hyrender.physics.MaskIslands;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.*;

/** Validate a single rigid hull using the same cut, slab and material contacts used on fracture. */
public final class BodyBlueprint {
    private BodyBlueprint() {}
    public static boolean connected(List<BlockBodyEntity.Cell> cells, BlockPos root) {
        var byPosition = new HashMap<BlockPos,BlockBodyEntity.Cell>();
        for (var c:cells) {
            if (c.cut()!=null && !MaskIslands.isConnected(c.cut().mask())) return false;
            if (byPosition.put(c.pos(),c)!=null) return false;
        }
        var first=byPosition.remove(root);
        if (first==null) return false;
        var contacts=new BlastStructuralCollapse.Contacts();
        var queue=new ArrayDeque<BlockBodyEntity.Cell>();
        queue.add(first);
        var directions=Direction.values();
        while (!queue.isEmpty() && !byPosition.isEmpty()) {
            var a=queue.remove();
            for (var d:directions) {
                var next=a.pos().offset(d);
                var b=byPosition.get(next);
                if (b!=null && contacts.touching(a.state(),a.cut(),b.state(),b.cut(),
                        d.getOffsetX(),d.getOffsetY(),d.getOffsetZ())) {
                    queue.add(b);
                    byPosition.remove(next);
                }
            }
        }
        return byPosition.isEmpty();
    }
}
