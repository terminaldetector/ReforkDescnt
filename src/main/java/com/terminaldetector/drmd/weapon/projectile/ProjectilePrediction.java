package com.terminaldetector.drmd.weapon.projectile;

import net.minecraft.util.math.Vec3d;
import java.util.function.BinaryOperator;

/** Short visual extrapolation between authoritative positions, never unlimited client travel. */
public final class ProjectilePrediction {
    public static final int MAX_LEAD_TICKS = 4;
    private Vec3d anchor;
    private Vec3d stopped;
    private int leadTicks;

    public void accept(Vec3d position) {
        anchor = position;
        stopped = null;
        leadTicks = 0;
    }

    public Vec3d advance(Vec3d current, Vec3d velocity) {
        if (anchor == null) accept(current);
        leadTicks = Math.min(MAX_LEAD_TICKS, leadTicks + 1);
        return anchor.add(velocity.multiply(leadTicks));
    }

    /** Stops speculative graphics at a surface until another authoritative position arrives. */
    public Vec3d advance(Vec3d current, Vec3d velocity, BinaryOperator<Vec3d> clipSegment) {
        if (stopped != null) return stopped;
        Vec3d start = leadTicks == 0 && anchor != null ? anchor : current;
        Vec3d end = advance(current, velocity);
        if (start.equals(end)) return end;
        Vec3d visible = clipSegment.apply(start, end);
        if (!visible.equals(end)) stopped = visible;
        return visible;
    }
}
