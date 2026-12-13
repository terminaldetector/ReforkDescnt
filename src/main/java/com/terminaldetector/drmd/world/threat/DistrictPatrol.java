package com.terminaldetector.drmd.world.threat;

import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import com.terminaldetector.drmd.forge.event.player.UseBlockCallback;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.block.Blocks;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

/** Local power and district purpose modify an existing patrol, never create a second roster. */
final class DistrictPatrol {
    private static final Zone[] ZONES = Zone.values();
    private static final Node[] NODES = Node.values();

    private DistrictPatrol() {}

    record Conditions(Node room, DistrictLedger.Power power, boolean responding) {
        static final Conditions OUTSIDE = new Conditions(null, DistrictLedger.Power.UNKNOWN, false);

        int sensors(Zone zone) {
            int base = DepthPatrol.sensorRange(zone);
            if (room == null) return base;
            if (power == DistrictLedger.Power.OFFLINE) return base / 2;
            if (room == Node.SERVICE) return base - 12;
            if (power == DistrictLedger.Power.UNKNOWN) return base;
            return Math.min(96,base + (responding ? 12 : 0) + (room == Node.POWER ? 6 : 0));
        }

        DepthPatrol.Unit unit(Zone zone, boolean scout, boolean timed, int slot, boolean hangar) {
            var normal = DepthPatrol.choose(zone,scout,timed,slot,hangar);
            if (room == null || scout || timed) return normal;
            if (power == DistrictLedger.Power.OFFLINE) return DepthPatrol.Unit.ORB;
            if (room == Node.SERVICE && normal == DepthPatrol.Unit.JET) return DepthPatrol.Unit.INTERCEPTOR;
            if (power == DistrictLedger.Power.ONLINE && responding) {
                if (slot > 0 && (room == Node.POWER || room == Node.DEPOT)) return DepthPatrol.Unit.REPAIR;
                if (slot == 0 && room == Node.HANGAR && zone != Zone.SURFACE)
                    return hangar ? DepthPatrol.Unit.JET : DepthPatrol.Unit.INTERCEPTOR;
            }
            return normal;
        }
    }

    static Conditions at(PlanetScale scale, SurvivalThreatState state, Vec3d origin, ThreatProgress.Phase phase) {
        if (scale == null) return Conditions.OUTSIDE;
        var pos = BlockPos.ofFloored(origin);
        var zone = PlanetInfrastructure.district(scale,pos.getX(),pos.getY(),pos.getZ());
        if (zone == null) return Conditions.OUTSIDE;
        Node nearest = Node.HUB;
        double best = Double.POSITIVE_INFINITY;
        for (var node : NODES) {
            double distance = pos.getSquaredDistance(PlanetInfrastructure.position(scale,zone,node));
            if (distance < best) { nearest = node; best = distance; }
        }
        return new Conditions(nearest,state.power(zone),switch (phase) {
            case WARNING, SEARCHING, HUNTING, SIEGE -> true;
            case QUIET, COOLDOWN -> false;
        });
    }

    /** Six single-block reads per second for a populated planet. The last measured state
     * survives unloading the supply room more than 200 blocks from the depot. */
    static void refresh(ServerWorld world, SurvivalThreatState state) {
        if (world.getPlayers().isEmpty()) return;
        var scale = PlanetScale.of(world);
        if (scale == null) return;
        var access = WorldAccess.of(world);
        for (var zone : ZONES) sample(access,scale,state,zone);
        for (var entry : state.actors()) {
            if (!(world.getEntity(entry.getKey()) instanceof DroneEntity drone) || !drone.isAlive()) continue;
            var zone = DepthPatrol.origin(drone);
            if (zone == null) continue;
            var phase = state.progress(entry.getValue().owner()).map(ThreatProgress.Snapshot::phase)
                    .orElse(ThreatProgress.Phase.QUIET);
            int range = at(scale,state,drone.getPos(),phase).sensors(zone);
            var sensor = drone.getAttributeInstance(EntityAttributes.GENERIC_FOLLOW_RANGE);
            if (sensor != null && sensor.getBaseValue() != range) sensor.setBaseValue(range);
        }
    }

    private static void sample(WorldAccess access, PlanetScale scale, SurvivalThreatState state, Zone zone) {
        var cell = access.readIfLoaded(PlanetInfrastructure.powerCell(scale,zone));
        if (cell.isPresent()) state.observePower(zone,cell.get().isOf(Blocks.REDSTONE_BLOCK)
                ? DistrictLedger.Power.ONLINE : DistrictLedger.Power.OFFLINE);
    }

    static void register() {
        UseBlockCallback.EVENT.register((user,level,hand,hit) -> {
            if (!(level instanceof ServerWorld world) || !(user instanceof ServerPlayerEntity player)
                    || hand != Hand.MAIN_HAND || !player.getMainHandStack().isEmpty()) return ActionResult.PASS;
            var scale = PlanetScale.of(world);
            var pos = hit.getBlockPos();
            var zone = depot(scale,pos);
            if (zone == null || !player.canInteractWithBlockAt(pos,0)
                    || !world.canPlayerModifyAt(player,pos) || WorldAccess.of(world).readIfLoaded(pos)
                    .filter(block -> block.isOf(Blocks.WAXED_CUT_COPPER)).isEmpty()) return ActionResult.PASS;
            return issue(world,player,scale,zone,pos) ? ActionResult.SUCCESS : ActionResult.PASS;
        });

        PlayerBlockBreakEvents.AFTER.register((level,user,pos,block,entity) -> {
            if (!(level instanceof ServerWorld world) || !(user instanceof ServerPlayerEntity player)
                    || !block.isOf(Blocks.WAXED_CUT_COPPER)) return;
            var scale = PlanetScale.of(world);
            var zone = depot(scale,pos);
            if (zone != null && world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS))
                issue(world,player,scale,zone,pos);
        });
    }

    /** Match the actual cache, not every copper block a player places in its room. */
    static Zone depot(PlanetScale scale, BlockPos pos) {
        if (scale == null) return null;
        var zone = PlanetInfrastructure.district(scale,pos.getX(),pos.getY(),pos.getZ());
        return zone != null && pos.equals(PlanetInfrastructure.depotCache(scale,zone)) ? zone : null;
    }

    private static boolean issue(ServerWorld world, ServerPlayerEntity player, PlanetScale scale, Zone zone, BlockPos pos) {
        if (!world.getServer().isOnThread() || !SurvivalThreatDirector.eligible(world,player)) return false;
        var state = SurvivalThreatState.get(world);
        sample(WorldAccess.of(world),scale,state,zone);
        var point = new ThreatProgress.Point(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5);
        if (!state.openDepot(zone,player.getUuid(),point,world.getTime(),SurvivalThreatDirector.enabled(world))) return false;
        // One engineering item stack per physical cache, shared by all players, no loose
        // item entity unless the recipient's inventory is completely full.
        var supplies = DepthPatrol.supplies(zone);
        if (zone == Zone.SURFACE) supplies.setCount(8);
        player.sendMessage(supplies.getName(),true);
        player.getInventory().offerOrDrop(supplies);
        world.playSound(null,pos,SoundEvents.BLOCK_BARREL_OPEN,SoundCategory.BLOCKS,.8f,1);
        return true;
    }
}
