package com.terminaldetector.drmd.route;


public final class EarthDrawWitness {
    private static int calls;
    private static int indices;
    public record Frame(int calls, int indices) {}

    private EarthDrawWitness() {}

    public static void rendered(int count) {
        calls++;
        indices += count;
    }

    private static int moonCalls;
    public static void moon(int indices){if(indices>0)moonCalls++;}
    public static int finishMoon(){int n=moonCalls;moonCalls=0;return n;}
    public static Frame finishFrame() {
        Frame result = new Frame(calls, indices);
        calls = 0;
        indices = 0;
        return result;
    }
}
