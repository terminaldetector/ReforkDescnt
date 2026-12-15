package com.terminaldetector.drmd.world.compat;

/** Server-thread budget shared by every recursive call in one upstream scheduling pass. */
public final class CubicScheduleBudget {
    public record Snapshot(long passes,long deferred,int maxCalls,long maxPassNanos){}
    private boolean active;
    private long start,deadline,passes,deferred,maxPassNanos;
    private int calls,maxCalls;
    /** BCC normally retains 16 prepared jobs per worker. Leave at least two
     * jobs per worker and recover in stages, with room for the next allocation. */
    public static int queueDivisor(long limit, long used, int last) {
        if (limit <= 0 || used < 0) return 1;
        long spare = limit-used;
        if (spare <= limit/10) return 8;
        if (spare <= limit/5) return 4;
        if (spare <= limit/4 && last >= 4) return 4;
        if (spare <= limit/3 && last > 1) return 2;
        return 1;
    }

    public void begin(long now,long allowanceNanos){
        start=now;deadline=now+Math.max(0,Math.min(Long.MAX_VALUE/2,allowanceNanos));active=true;calls=0;passes++;
    }
    /** False means still pending, exactly as an unfinished asynchronous dependency. */
    public boolean admit(long now){
        if(!active)return true;
        calls++;
        if(now-deadline>=0){deferred++;return false;}
        return true;
    }
    public void end(long now){
        if(active){maxCalls=Math.max(maxCalls,calls);maxPassNanos=Math.max(maxPassNanos,Math.max(0,now-start));active=false;}
    }
    public Snapshot snapshot(){return new Snapshot(passes,deferred,maxCalls,maxPassNanos);}
}
