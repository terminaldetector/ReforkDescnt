package com.terminaldetector.drmd.world.reactor;

/** The block palette owns the last stable rating and the escape clock, including
 * during a grid transfer. Each pulse consumes five loaded seconds. */
public record ReactorCycle(int stage, int pulses, boolean station) {
    public static final int COMPACT=0, SHIP=1, STATION=2, CRITICAL=3, SPENT=4;
    public static final int PULSE_TICKS=100, MAX_PULSES=4;

    public record Layout(int coils, int stabilizers, int emitters) {
        /** The six bits run in opposite pairs. A pair of axial sockets and
         * four coplanar coils work in any grid orientation, including after landing. */
        static Layout measure(int coils, int stabilizers, int emitters) {
            int best=-1;
            Layout result=null;
            for (int axis : new int[]{3,12,48}) {
                int ring = coils & ~axis;
                int c = Integer.bitCount(ring);
                int s = Integer.bitCount(stabilizers & axis);
                int e = Integer.bitCount(emitters & ring);
                int score = c*16+s*5+e;
                if (score>best) {
                    best=score;
                    result=new Layout(c,s,e);
                }
            }
            return result;
        }

        public int capacity() {
            if (coils<4 || stabilizers==0) return COMPACT;
            return stabilizers==2 && emitters==4 ? STATION : SHIP;
        }
    }

    public static ReactorCycle stable(int stage) {
        return new ReactorCycle(stage,0,stage==STATION);
    }

    public int signal() {
        return switch (stage) {
            case COMPACT -> 4;
            case SHIP -> 10;
            case STATION -> 15;
            default -> 0;
        };
    }

    public int seconds() { return pulses*PULSE_TICKS/20; }

    public ReactorCycle advance(Layout layout) {
        if (layout==null || stage==SPENT) return this;
        int target=stage==CRITICAL ? station ? STATION : SHIP : stage;
        int capacity=layout.capacity();
        if (capacity>=target) return stable(capacity);
        if (stage!=CRITICAL) return new ReactorCycle(CRITICAL,MAX_PULSES,stage==STATION);
        return pulses<=1 ? stable(SPENT) : new ReactorCycle(CRITICAL,pulses-1,station);
    }
}
