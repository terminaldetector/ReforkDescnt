package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.BlockPos;

/** Read-only macroplan for the editor. The same structures supply density in the live generator. */
public final class PlanetSurvey {
    private PlanetSurvey() {}

    public static int lunarY(PlanetScale scale,int district) {
        return LunarDistricts.of(scale).altitude(district);
    }

    public static double lunarSection(PlanetScale scale,int x,int y,int z) {
        var rooms=LunarDistricts.of(scale);
        return Math.min(rooms.wall(x,y,z),ArchonMoon.routeWall(x,y,z,scale.moonCenterY()));
    }

    public static BlockPos lunarBay(PlanetScale scale,int district) {
        return new BlockPos(LunarDistricts.bayX(),lunarY(scale,district),LunarDistricts.bayZ());
    }

    /** Show the actual port footprint, including the ramps and the lower rim of the coastal terrace. */
    public static boolean port(BabelComplex.Site site,int x,int z) {
        var cell=site.cell(x,site.y()+4,z);
        return cell!=null && cell!=BabelComplex.Cell.AIR || site.cell(x,site.y(),z)==BabelComplex.Cell.DECK
                || site.cell(x,site.y()+BabelHarbour.DECK_Y,z)==BabelComplex.Cell.DECK;
    }
}
