package com.terminaldetector.drmd.world.portal;

import com.terminaldetector.drmd.world.contraption.BodyVolumePlan.Column;
import com.terminaldetector.drmd.world.edit.LoadedCubeRay;
import net.minecraft.util.math.Vec3d;
import java.util.LinkedHashMap;
import java.util.Map;

/** Prefetch only the next few touched cubes and their collision neighbours.
 * Ordered from the cursor out so the current obstruction is always served first. */
public final class PortalBeamPlan {
    public static final int AHEAD = 48;
    private PortalBeamPlan() {}

    static Map<Long,Column> columns(Vec3d from, Vec3d to, int low, int high) {
        if (from.squaredDistanceTo(to) > AHEAD * AHEAD + 1e-6) return Map.of();
        var wanted = new LinkedHashMap<Long,Column>();
        double fraction = LoadedCubeRay.fraction(from.x, from.y, from.z, to.x, to.y, to.z, (cx, cy, cz) -> {
            if (cy < low || cy > high) return true;
            int bottom = Math.max(low, cy - 1);
            int top = Math.min(high, cy + 1);
            for (int x = cx - 1; x <= cx + 1; x++) {
                for (int z = cz - 1; z <= cz + 1; z++) {
                    var next = new Column(x, z, bottom, top);
                    wanted.merge(next.key(), next, (a, b) -> new Column(a.x(), a.z(),
                            Math.min(a.minY(), b.minY()), Math.max(a.maxY(), b.maxY())));
                }
            }
            return true;
        });
        return fraction == 1 ? wanted : Map.of();
    }
}
