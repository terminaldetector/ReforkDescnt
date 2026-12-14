package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.BlockPos;

import static com.terminaldetector.drmd.world.level.BabelComplex.Cell;
import static com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile.*;

/**
 * Shared by the native density router, surface rule, survey and flight controller.
 * World coordinates stay signed ints throughout (in particular above Y=4095).
 * Nothing is replayed on chunk load: a damaged gantry stays damaged.
 */
public final class LunarTransferRoute {
    public static final int STATIONS = 4;
    public static final int LAUNCH_Y = ContinuumTerrain.SURFACE_LIMIT_Y;
    public static final int PILOT_X = ArchonMoon.CENTER_X, Z = ArchonMoon.CENTER_Z;
    public static final int CARGO_X = LunarDistricts.bayX();
    private static final LunarTransferRoute[] PLANS = plans();

    private static LunarTransferRoute[] plans() {
        PlanetScale[] scales = PlanetScale.values();
        var result = new LunarTransferRoute[scales.length];
        for (var scale : scales) result[scale.ordinal()] = new LunarTransferRoute(scale);
        return result;
    }

    public static LunarTransferRoute of(PlanetScale scale) { return PLANS[scale.ordinal()]; }

    private final int[] decks;
    private final int[] pilotStops;
    private final int[] cargoStops;

    private LunarTransferRoute(PlanetScale scale) {
        decks = new int[] {
                altitude(scale, MOON_FAR_START), altitude(scale, MOON_APPROACH_START),
                MOON_BASE_Y - 96, scale.moonTopY() + 96
        };
        var district = LunarDistricts.of(scale);
        cargoStops = new int[] { LAUNCH_Y, decks[0], decks[1], decks[2], MOON_BASE_Y,
                district.altitude(0), district.altitude(1) };
        // Include the older side galleries too. They don't all coincide with L1..L7.
        pilotStops = new int[STATIONS + 3 + 7 + ArchonMoon.junctionCount() * 2];
        int i = 0;
        for (int deck : decks) pilotStops[i++] = deck;
        pilotStops[i++] = LAUNCH_Y;
        pilotStops[i++] = MOON_BASE_Y;
        pilotStops[i++] = scale.moonTopY();
        for (int b = 0; b < 7; b++) pilotStops[i++] = district.altitude(b);
        for (int b = 0; b < ArchonMoon.junctionCount(); b++) {
            int level = ArchonMoon.junctionY(scale.moonCenterY(), b);
            pilotStops[i++] = level;
            pilotStops[i++] = 2 * scale.moonCenterY() - level;
        }
    }

    private static int altitude(PlanetScale scale, int height) {
        double radius = scale.earthRadius() + height;
        return (int)Math.ceil(scale.earthCenterY() + Math.sqrt(radius*radius - PILOT_X*PILOT_X - Z*Z));
    }

    public int deck(int station) { return decks[station]; }

    public BlockPos repairDeck(int station) {
        return new BlockPos(PILOT_X + 52, deck(station) + 1, Z);
    }

    public boolean inRange(double y, boolean cargo) {
        return y >= LAUNCH_Y && y <= (cargo ? cargoStops[cargoStops.length-1] : decks[3]);
    }

    public double nextStop(double y, int direction, boolean cargo, double trailingMargin) {
        double distance = Double.POSITIVE_INFINITY;
        for (int stop : cargo ? cargoStops : pilotStops) {
            double ahead = (stop - y) * direction;
            if (ahead >= -trailingMargin) distance = Math.min(distance, ahead);
        }
        return distance;
    }

    // All gantries are in otherwise empty space. Reserve a single lattice cell
    // around solids in NOISE, then cut the exact walkable shape in SURFACE.
    private int station(int y) {
        if (y < decks[0] - 48 || y > decks[3] + 48) return -1;
        for (int i=0; i<STATIONS; i++) if (Math.abs(y-decks[i]) <= 48) return i;
        return -1;
    }

    private static boolean envelope(int x, int h, int z, boolean cargo) {
        int u = x - PILOT_X, v = Math.abs(z - Z);
        int r = Math.max(Math.abs(u), v);
        if (Math.abs(h)<=32 && r>=16 && r<=48) return true;
        if (Math.abs(h)<=20 && u>=24 && u<=72 && v<=16) return true;
        if (!cargo) return false;
        int freight = Math.max(Math.abs(x-CARGO_X),v);
        return Math.abs(h)<=24 && freight>=68 && freight<=88
                || Math.abs(h)<=12 && x>=CARGO_X+76 && u<=-28 && v<=8;
    }

    static boolean transferSpace(PlanetScale scale, int y) {
        return y>=3_300 && (y<MOON_BASE_Y || y>=scale.moonTopY());
    }

    // Leave other mods' surface rules alone outside each gantry and its
    // interpolation fringe, even for terrain contributed above the far pole.
    boolean inFootprint(int x, int y, int z) {
        return x>=CARGO_X-96 && x<=PILOT_X+80 && z>=Z-96 && z<=Z+96 && station(y)>=0;
    }

    boolean reserve(int x, int y, int z) {
        int i = station(y);
        return i>=0 && envelope(x, y-decks[i], z, i<3);
    }

    /** All material calls here are confined to the empty transfer bands, including
     * the interpolation fringe beyond the positive NOISE samples. */
    Cell cell(int x, int y, int z) {
        int i = station(y);
        if (i<0) return Cell.AIR;
        int h = y-decks[i], u = x-PILOT_X, v = Math.abs(z-Z), a = Math.abs(u);
        int r = Math.max(a,v), along = Math.min(a,v);
        if (r>=24 && r<=36) {
            if (h==0) {
                if (r==24) return along%8==0 ? Cell.LIGHT : Cell.GUIDE;
                if (r==36) return Cell.FRAME;
                return along==0 || along==1 ? Cell.GUIDE : Cell.DECK;
            }
            if (r==34 && along==34 && Math.abs(h)<=24)
                return Math.abs(h)%8==0 ? Cell.LIGHT : Cell.RIB;
            if (Math.abs(h)==20 && r==34) return along<=2 ? Cell.LIGHT : Cell.FRAME;
            if (r==34 && along<=6 && Math.abs(h)>=20-along && Math.abs(h)<=21-along)
                return h>0 ? Cell.GUIDE : Cell.HAZARD;
        }
        // East workshop opens directly onto the pilot ring. Windows face both
        // directions and the repair tables have clear standing room in front.
        if (u>=37 && u<=64 && v<=10 && h>=0 && h<=10) {
            if (h==0) return v==0 ? Cell.GUIDE : Cell.DECK;
            if (h==10) return v==0 && u%4==0 ? Cell.LIGHT : Cell.SHELL;
            if (u==37 && v<=4 && h<=6) return Cell.AIR;
            if (u==64 && v==0 && h==4) return Cell.POWER;
            if (u==63 && v==0 && h==4) return Cell.INDICATOR;
            if (v==10 || u==64 || u==37)
                return u%8==0 || h==1 ? Cell.RIB : h<7 ? Cell.GLASS : Cell.SHELL;
            if (h==1 && u==52 && v==4) return z>Z ? Cell.SERVICE : Cell.WORKBENCH;
            if (h==1 && v==9 && u%4<2) return i%2==0 ? Cell.PANEL : Cell.COOLANT;
        }
        // The last (far-side) stop has no cargo shaft. Keep each lower freight
        // opening wider than the entire 127 x 127 loading bore.
        if (i<3) {
            int dx = Math.abs(x-CARGO_X);
            int freight = Math.max(dx,v);
            if (freight>=72 && freight<=84) {
                if (h==0) {
                    if (freight==72) return Math.min(dx,v)%12==0 ? Cell.LIGHT : Cell.HAZARD;
                    return freight==84 ? Cell.FRAME : Cell.DECK;
                }
                if (dx==80 && v==80 && Math.abs(h)<=16)
                    return Math.abs(h)%8==0 ? Cell.LIGHT : Cell.RIB;
            }
            if (x>CARGO_X+84 && u<-36 && v<=4) {
                if (h==0) return v==0 ? Cell.GUIDE : Cell.DECK;
                if (h==1 && v==4) return u%12==0 ? Cell.LIGHT : Cell.FRAME;
            }
        }
        return Cell.AIR;
    }
}
