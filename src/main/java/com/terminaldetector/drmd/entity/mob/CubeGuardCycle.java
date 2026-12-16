package com.terminaldetector.drmd.entity.mob;

/** One aperture at a time. Moving past an edge or changing targets restarts the warning. */
public final class CubeGuardCycle {
    public static final int WARNING = 16, REST = 24;
    public enum Face { OFF, EAST, WEST, UP, DOWN, SOUTH, NORTH }
    private Face active = Face.OFF;
    private int readyAt, tracked;

    public static Face facing(double x, double y, double z) {
        double a = Math.abs(x), b = Math.abs(y), c = Math.abs(z);
        if (a + b + c < 1e-6) return Face.OFF;
        if (a >= b && a >= c) return x >= 0 ? Face.EAST : Face.WEST;
        if (b >= c) return y >= 0 ? Face.UP : Face.DOWN;
        return z >= 0 ? Face.SOUTH : Face.NORTH;
    }

    public Face active() { return active; }
    public boolean resting(int tick) { return active == Face.OFF && tick < readyAt; }

    public boolean update(int tick, int target, Face next) {
        if (resting(tick)) return false;
        if (next == Face.OFF || active != next || tracked != target) {
            active = next;
            tracked = target;
            readyAt = next == Face.OFF ? tick : tick + WARNING;
            return false;
        }
        if (tick < readyAt) return false;
        active = Face.OFF;
        readyAt = tick + REST;
        return true;
    }
}
