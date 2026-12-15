package com.terminaldetector.drmd.world.warp;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.function.Predicate;

/** Test the entire body between successive positions, including narrow obstacles. */
final class WarpPath {
    static final int RANGE = 8;
    private WarpPath() {}

    static Vec3d offset(Box body, Vec3d look, Vec3d supportUp, Predicate<Box> clear) {
        if (supportUp != null) {
            // A slight downward look should keep a grounded player on their local floor.
            double vertical = look.dotProduct(supportUp);
            if (vertical < 0) look = look.subtract(supportUp.multiply(vertical));
        }
        if (!Double.isFinite(look.lengthSquared()) || look.lengthSquared() < 1e-6) return Vec3d.ZERO;
        var step = look.normalize().multiply(.25);
        var sweep = body.contract(1e-6).stretch(step);
        int steps = 0;
        while (steps < RANGE * 4 && clear.test(sweep.offset(step.multiply(steps)))) steps++;
        return steps < 4 ? Vec3d.ZERO : step.multiply(steps);
    }
}
