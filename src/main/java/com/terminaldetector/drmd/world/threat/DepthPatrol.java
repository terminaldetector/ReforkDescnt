package com.terminaldetector.drmd.world.threat;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

/** Planetary choices for the existing finite Survival roster. Never changes the episode
 * clock, actor caps, save-owned recon roles, damage or health of any chassis. */
final class DepthPatrol {
    private static final String BAND = "drmd.earth.band=";
    private static final Zone[] ZONES = Zone.values();
    private static final String[] ZONE_TAGS = java.util.Arrays.stream(ZONES)
            .map(zone -> BAND + zone.name()).toArray(String[]::new);

    static Zone origin(DroneEntity drone) {
        for (var zone : ZONES) if (drone.getCommandTags().contains(ZONE_TAGS[zone.ordinal()])) return zone;
        return null;
    }

    enum Unit { ORB, REPAIR, INTERCEPTOR, JET }
    private DepthPatrol() {}

    static int sensorRange(Zone zone) {
        return switch (zone) {
            case SURFACE -> 60;
            case INDUSTRY -> 66;
            case RESEARCH -> 72;
            case FORTRESS -> 80;
            case ENERGY -> 88;
            case CORE -> 96;
        };
    }

    static Unit choose(Zone zone, boolean scout, boolean timed, int slot, boolean hangar) {
        // Saved recon requires exactly SUPPORT_ORB then ASSAULT_ORB.
        if (scout) return Unit.REPAIR;
        if (timed || zone == Zone.SURFACE) return Unit.ORB;
        if (slot > 0) return Unit.REPAIR;
        return switch (zone) {
            case SURFACE, INDUSTRY -> Unit.ORB;
            case RESEARCH -> Unit.INTERCEPTOR;
            case FORTRESS, ENERGY, CORE -> hangar ? Unit.JET : Unit.INTERCEPTOR;
        };
    }

    /** Flat, axial, diagonal, then oblique probes. Every eight candidates include both
     * directions of a vertical shaft. No scans or additional chunk requests. */
    static Vec3d candidate(Vec3d origin, int index, int turn) {
        int group = index >> 3;
        double radius = 28 + 2 * group;
        int direction = index & 7;
        if (direction >= 6) return origin.add(0, direction == 6 ? radius : -radius, 0);
        double angle = ((direction + turn) & 3) * Math.PI / 2 + (group / 4) * Math.PI / 4;
        double height = direction < 4 ? 0 : (direction == 4 ? 1 : -1) * radius * .6;
        double span = height == 0 ? radius : radius * .8;
        return origin.add(Math.cos(angle) * span, height, Math.sin(angle) * span);
    }

    /** Six close probes inside the existing support radius (500 / 80 blocks).
     * Keep two ordinary probes per budget for a partner separated by a wall. */
    static Vec3d pairedCandidate(Vec3d origin, Vec3d leader, int index, int turn) {
        if (leader == null || (index & 7) >= 6) return candidate(origin,index,turn);
        double step = 4 + (index >> 3) % 3;
        return switch (Math.floorMod((index & 7) + Math.floorMod(turn,6),6)) {
            case 0 -> leader.add(step,0,0);
            case 1 -> leader.add(-step,0,0);
            case 2 -> leader.add(0,0,step);
            case 3 -> leader.add(0,0,-step);
            case 4 -> leader.add(0,step,0);
            default -> leader.add(0,-step,0);
        };
    }

    static DroneEntity create(ServerWorld world, Zone zone, Unit unit, int sensorRadius) {
        DroneEntity drone = unit == Unit.JET ? ModEntities.JET.create(world) : ModEntities.ORB.create(world);
        if (drone == null) return null;
        if (unit == Unit.REPAIR) drone.applyRole(AiRole.SUPPORT);
        if (unit == Unit.INTERCEPTOR) drone.applyRole(AiRole.INTERCEPTOR);
        drone.getAttributeInstance(EntityAttributes.GENERIC_FOLLOW_RANGE).setBaseValue(sensorRadius);
        // Persist the origin with the actor. Moving it down a shaft cannot upgrade the salvage.
        drone.addCommandTag(ZONE_TAGS[zone.ordinal()]);
        return drone;
    }

    /** One bonus stack at most, only on real patrol deaths. Keep the ordinary drone drops. */
    static void salvage(ServerWorld world, DroneEntity drone) {
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_LOOT)) return;
        var zone = origin(drone);
        if (zone != null && drone.getRandom().nextInt(100) < salvageChance(zone)) drone.dropStack(supplies(zone));
    }

    static ItemStack supplies(Zone zone) {
        return switch (zone) {
            case SURFACE -> new ItemStack(ModItems.ENERGY_CELL);
            case INDUSTRY -> new ItemStack(ModWorldBlocks.DRILL_RIG);
            case RESEARCH -> new ItemStack(ModWorldBlocks.GRAVITY_SCANNER);
            case FORTRESS -> new ItemStack(ModWorldBlocks.TUNNEL_DRILL_RIG);
            case ENERGY -> new ItemStack(ModWorldBlocks.GRAVITY_GENERATOR);
            case CORE -> new ItemStack(ModItems.ACCELERATOR_MODULE_RED);
        };
    }

    static int salvageChance(Zone zone) {
        return switch (zone) {
            case SURFACE -> 8;
            case INDUSTRY -> 12;
            case RESEARCH -> 16;
            case FORTRESS -> 20;
            case ENERGY -> 24;
            case CORE -> 28;
        };
    }
}
