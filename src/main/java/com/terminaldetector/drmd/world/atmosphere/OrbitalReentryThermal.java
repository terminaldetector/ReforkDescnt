package com.terminaldetector.drmd.world.atmosphere;

import net.minecraft.server.world.ServerWorld;

import java.util.Map;
import java.util.WeakHashMap;

/** Bounded game heat and pending wear for authored orbital blocks. */
public final class OrbitalReentryThermal {
    public static final State COLD = new State(0, 0);
    public static final double MAX_WEAR_PER_FRAME = 1.5;
    private static final double HEATING_SPEED = 30;
    private static final double MAX_WEAR = 4;
    private static final int MAX_MATERIAL_UPDATES_PER_TICK = 16;
    private static final Map<ServerWorld, Budget> BUDGETS = new WeakHashMap<>();

    public record State(double heat, double wear) {
        public State {
            heat = bound(heat, 1);
            wear = bound(wear, MAX_WEAR);
        }

        public State spend(double amount) {
            return new State(heat, wear - amount);
        }
    }

    private static final class Budget {
        long tick = Long.MIN_VALUE;
        int used;
    }

    private OrbitalReentryThermal() {}

    public static double exposure(double y, int topY, double speed) {
        if (speed <= HEATING_SPEED) return 0;
        return exposureAtDensity(AtmosphereColumn.sampleContinuum(y, topY).density(), speed);
    }

    public static double exposureAtDensity(double density, double speed) {
        return bound(density, 1) * bound((speed - HEATING_SPEED) / 85, 1);
    }

    public static boolean canHeat(double speedSquared) {
        return Double.isFinite(speedSquared) && speedSquared > HEATING_SPEED * HEATING_SPEED;
    }

    public static State advance(State previous, double exposure, double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) return previous;
        exposure = bound(exposure, 1);
        double rate = exposure > previous.heat() ? 2 : 1.15;
        double heat = previous.heat() + (exposure - previous.heat()) * -Math.expm1(-rate * seconds);
        double wear = previous.wear();
        if (exposure > 0) {
            wear += Math.max(0, (heat + previous.heat()) * .5 - .45) * exposure * 24 * seconds;
        } else {
            wear *= Math.exp(-2 * seconds);
            // Once both values are below any display or material effect, retire cold orbiters.
            if (heat < 1.0 / 512 && wear < 1.0 / 512) return COLD;
        }
        return new State(heat, wear);
    }

    /** Claims only processing work. An exhausted budget leaves stored wear for a later frame. */
    public static boolean tryMaterialUpdate(ServerWorld world) {
        if (!world.getServer().isOnThread()) return false;
        var budget = BUDGETS.computeIfAbsent(world, ignored -> new Budget());
        long now = world.getTime();
        if (now != budget.tick) {
            budget.tick = now;
            budget.used = 0;
        }
        if (budget.used >= MAX_MATERIAL_UPDATES_PER_TICK) return false;
        budget.used++;
        return true;
    }

    private static double bound(double value, double max) {
        return Double.isFinite(value) ? Math.max(0, Math.min(max, value)) : 0;
    }
}
