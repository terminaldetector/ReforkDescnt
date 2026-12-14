package com.terminaldetector.drmd.world.subspace;

import net.minecraft.util.math.Vec3d;

import java.util.function.BiPredicate;

/** The committed length is measured in actual server moves. Later warnings can shorten it only. */
public final class SubspacePass {
    public static final int MAX_STEPS=12;
    public static final int WINDUP=20;
    private static final double RADIUS=9.5;

    private SubspacePass() {}

    public static double speed(boolean boss,int phase) {
        return boss ? .81+.13*(phase-1) : .69;
    }

    public static boolean inBounds(Vec3d origin,Vec3d home,Vec3d motion) {
        double next=origin.add(motion).squaredDistanceTo(home);
        return next<=RADIUS*RADIUS || next<origin.squaredDistanceTo(home);
    }

    public static int preview(Vec3d origin,Vec3d home,Vec3d step,int limit,BiPredicate<Vec3d,Vec3d> clear) {
        int count=0;
        limit=Math.min(limit,MAX_STEPS);
        var triple=step.multiply(3);
        while(count<limit) {
            // Three server moves fit in the flight probe's four-block limit, even in phase 3.
            // A blocked diagonal broadphase may still contain a clear staircase of short sweeps.
            if(count+3<=limit && origin.add(triple).squaredDistanceTo(home)<=RADIUS*RADIUS
                    && clear.test(origin,triple)) {
                count+=3;
                origin=origin.add(triple);
                continue;
            }
            if(!inBounds(origin,home,step) || !clear.test(origin,step))break;
            origin=origin.add(step);
            count++;
        }
        return count;
    }
}
