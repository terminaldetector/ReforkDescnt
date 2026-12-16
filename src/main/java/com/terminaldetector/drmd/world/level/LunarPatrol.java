package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.Vec3d;

import java.util.List;

/** District rosters refer to registered encounter variants, so leases and AI remain shared. */
final class LunarPatrol {
    private static final List<String> LOGISTICS = List.of("jet", "drone_support", "shapes_rocket", "rocket", "tripod");
    private static final List<String> INDUSTRY = List.of("drone_grav", "orb", "drone_support", "spider_turret", "shapes_laser", "tripod_medium");
    private static final List<String> RESEARCH = List.of("scanner", "oblivion_seeker", "teleport_flyer", "drone_laser");
    private static final List<String> COMMAND = List.of("drone_heavy_elite", "jet", "shapes_rocket", "drone_artillery", "tripod_heavy","tripod_flying");
    private static final List<String> SHIELD = List.of("air_mine", "rocket", "drone_interceptor", "reactor_keeper", "tripod_colossus", "cube_guard");
    private static final List<String> REACTOR = List.of("reactor_keeper", "drone_heavy_elite", "end_reactor_boss", "orb");

    private LunarPatrol() {}

    static boolean inRange(Vec3d pos) {
        return ArchonMoon.surfaceDepth(pos.x, pos.y, pos.z) >= -96;
    }

    static boolean inRange(PlanetScale scale, Vec3d pos) {
        return scale == null ? inRange(pos) : scale.moonDepth(pos.x, pos.y, pos.z) >= -96;
    }

    static ArchonMoon.Layer district(PlanetScale scale, Vec3d pos) {
        return scale == null ? ArchonMoon.layerAt(pos.x, pos.y, pos.z) : scale.moonLayer(pos.x, pos.y, pos.z);
    }

    static List<String> districtRoster(Vec3d pos) {
        return districtRoster(ArchonMoon.layerAt(pos.x,pos.y,pos.z));
    }

    static List<String> districtRoster(ArchonMoon.Layer layer) {
        return switch (layer) {
            case LOGISTICS -> LOGISTICS;
            case INDUSTRY -> INDUSTRY;
            case RESEARCH -> RESEARCH;
            case COMMAND -> COMMAND;
            case SHIELD -> SHIELD;
            case REACTOR -> REACTOR;
            default -> List.of(); // The exterior and first crust keep the full existing bestiary.
        };
    }

    /** Alternating axial and lateral approaches let the same patrol use shafts and large chambers. */
    static Vec3d candidate(Vec3d player, int index, int ownerHash, boolean flying) {
        double angle = (index + (ownerHash & 31)) * 2.399963229728653;
        double distance = 28 + (index % 3) * 8;
        boolean axial = flying && (index & 1) == 0;
        double horizontal = axial ? 4 : distance;
        double vertical = flying ? ((index & 2) == 0 ? 1 : -1) * (axial ? distance : 5) : 0;
        return player.add(Math.cos(angle) * horizontal, vertical, Math.sin(angle) * horizontal);
    }
}
