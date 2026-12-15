package com.terminaldetector.drmd.flight;

import com.mojang.brigadier.CommandDispatcher;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.DescentPlayerData.GliderBerth;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.entity.SolHardpoints;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.gravity.GravityMount;
import com.terminaldetector.drmd.world.mega.UfoControlSystem;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import static net.minecraft.server.command.CommandManager.literal;

/** Free-flight Sol has one owner and a single persistent berth. Neither toggling
 * flight nor logging in summons it. The pilot keeps the actual slots and cargo. */
public final class GliderParking {
    private GliderParking() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(literal("drmdglider")
                .executes(c -> status(c.getSource().getPlayerOrThrow()))
                .then(literal("park").executes(c -> park(c.getSource().getPlayerOrThrow())))
                .then(literal("recover").executes(c -> recover(c.getSource().getPlayerOrThrow()))));
    }

    private static int tell(ServerPlayerEntity player, String message, int result) {
        player.sendMessage(Text.literal(message), false);
        return result;
    }

    private static int status(ServerPlayerEntity player) {
        var berth = DescentPlayerData.get(player).gliderBerth();
        return tell(player, berth == null ? "Парковка глайдера • /drmdglider park"
            : "Sol • " + berth.dimension() + " • " + berth.pos().toShortString()
                + " • ПКМ для посадки. Если корпус пропал, на месте стоянки введите /drmdglider recover", 1);
    }

    public static int park(ServerPlayerEntity player) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || UfoControlSystem.controls(player)) return 0;
        var data = DescentPlayerData.get(player);
        if (player.getVehicle() instanceof PyroShipEntity ship) {
            // Normal, independently placed Sol and Pyro retain their own inventory.
            var exit = GravityMount.uprightDismountPosition(player, ship);
            if (exit.isEmpty()) return tell(player, "Нет свободного места для выхода.", 0);
            ship.dismountAt(player, exit.get());
            return player.hasVehicle() ? 0 : 1;
        }
        if (data.isGliderParked()) return status(player);
        if (player.hasVehicle() || !data.isEnabled())
            return tell(player, "Для парковки включите свободный полёт 6DoF.", 0);

        var world = player.getServerWorld();
        var hull = ModEntities.PYRO_SHIP.create(world);
        if (hull == null) return 0;
        var forward = data.shipForward(player);
        var right = data.shipRight(player);
        var pivot = player.getPos().add(0, player.getStandingEyeHeight(), 0).subtract(data.shipUp(player).multiply(SolHardpoints.CENTRE_HEIGHT));
        // Leave the suit in place. Check the complete swept volume so we cannot
        // place a hull through walls or bring neighboring cubes into memory.
        for (var axis : new Vec3d[]{forward, right, right.negate(), forward.negate()}) {
            var offset = axis.multiply(2.3);
            var at = pivot.add(offset);
            hull.refreshPositionAndAngles(at.x, at.y, at.z, player.getYaw(), player.getPitch());
            var box = hull.getBoundingBox();
            var sweep = box.stretch(offset.negate());
            if (box.intersects(player.getBoundingBox()) || sweep.minY < world.getBottomY()
                    || sweep.maxY > world.getTopY() || !world.getWorldBorder().contains(sweep)
                    || !GravityMount.loadedSpace(world, sweep) || !world.isSpaceEmpty(player, sweep)
                    || !world.getOtherEntities(player, box, e -> e.canHit() && !e.isSpectator()).isEmpty()) continue;
            hull.parkPersonalGlider(player);
            if (!world.spawnEntity(hull)) return 0;
            data.setGliderBerth(new GliderBerth(hull.getUuid(), world.getRegistryKey().getValue().toString(), hull.getBlockPos()));
            // Remain in the suit, including in orbit. H still toggles suit flight.
            data.setFlightVelocity(Vec3d.ZERO);
            player.setVelocity(Vec3d.ZERO);
            player.velocityModified = true;
            ModNetworking.syncPlayer(player, data);
            return status(player);
        }
        return tell(player, "Для парковки нужно свободное место рядом с пилотом.", 0);
    }

    public static int board(ServerPlayerEntity player, PyroShipEntity hull) {
        if (!hull.isPersonalGlider() || hull.isRemoved() || player.getWorld() != hull.getWorld()
                || !player.isAlive() || player.isSpectator() || player.hasVehicle() || player.isSleeping()
                || UfoControlSystem.controls(player) || player.squaredDistanceTo(hull) > 49) return 0;
        if (!player.getUuid().equals(hull.getOwnerUuid())) return tell(player, "Это глайдер другого пилота.", 0);
        var data = DescentPlayerData.get(player);
        var berth = data.gliderBerth();
        if (berth == null || !berth.hull().equals(hull.getUuid())) return 0;
        if (!data.isEnabled()) FlightSystem.enableWithoutMount(player, data);
        if (!data.isEnabled()) return 0;
        // The client now draws the personal Sol at its pilot. No item or
        // replacement entity is created, even on repeated interaction packets.
        data.setGliderBerth(null);
        hull.discard();
        ModNetworking.syncPlayer(player, data);
        player.sendMessage(Text.translatable("message.drmd.ship.boarded", hull.getName()), false);
        return 1;
    }

    /** Repair a missing entity after administrative removal or an interrupted
     * world save. This never recalls a parked ship from an unloaded location. */
    private static int recover(ServerPlayerEntity player) {
        var data = DescentPlayerData.get(player);
        var berth = data.gliderBerth();
        if (berth == null || !player.isAlive() || player.isSpectator() || player.hasVehicle()) return 0;
        var world = player.getServerWorld();
        if (!world.getRegistryKey().getValue().toString().equals(berth.dimension())
                || player.squaredDistanceTo(Vec3d.ofCenter(berth.pos())) > 36
                || !GravityMount.loadedSpace(world, new net.minecraft.util.math.Box(berth.pos()))) return status(player);
        if (world.getEntity(berth.hull()) != null) return tell(player, "Глайдер на месте. Нажмите ПКМ по корпусу.", 0);
        data.setGliderBerth(null);
        ModNetworking.syncPlayer(player, data);
        return tell(player, "Связь с личным глайдером восстановлена.", 1);
    }

    /** Old save of an already boarded entity must not become another ship. An
     * offline pilot has no live player data, so keep their hull until login. */
    public static void validate(ServerWorld world, PyroShipEntity hull) {
        if (hull.getOwnerUuid() == null) return;
        var player = world.getServer().getPlayerManager().getPlayer(hull.getOwnerUuid());
        if (player == null) return;
        var berth = DescentPlayerData.get(player).gliderBerth();
        if (berth == null || !berth.hull().equals(hull.getUuid())) hull.discard();
    }
}
