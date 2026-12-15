package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.DescentCamera;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.flight.UfoControlClient;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.entity.SolHardpoints;
import com.terminaldetector.drmd.flight.GliderObserver;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.inventory.DroneInventory;
import com.terminaldetector.drmd.physics.OrientationFrame;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;

import java.util.function.IntFunction;

/** One world model for a wearable, piloted or parked Sol. Does not spawn a second vehicle. */
public final class SolPilotRenderer {
    private SolPilotRenderer() {}

    public static boolean freeHull(PlayerEntity player) {
        if (player == null || player.hasVehicle() || !player.isAlive() || player.isSpectator() || player.isSleeping()) return false;
        var data = DescentPlayerData.get(player);
        return data.isEnabled() && !data.isGliderParked() && !UfoControlClient.active();
    }

    public static boolean replacePilot(PlayerEntity pilot, float delta, MatrixStack matrices,
                                       VertexConsumerProvider consumers, int light) {
        MinecraftClient client = MinecraftClient.getInstance();
        // Only world passes own a view. The inventory mannequin and detached GUI renders stay vanilla.
        if (!(client.worldRenderer instanceof WorldRenderEvents.ViewOwner owner)) return false;
        var view = owner.drmd$currentView();
        if (view == null || view.world() != pilot.getWorld()) return false;
        if (pilot.getVehicle() instanceof PyroShipEntity ship) {
            // The physical vehicle renderer already owns this hull.
            return ship.getFirstPassenger() == pilot && !ship.isRemoved();
        }
        if (pilot.hasVehicle() || !pilot.isAlive() || pilot.isSpectator() || pilot.isSleeping() || pilot.isInvisible()) return false;
        if (pilot == client.player) {
            if (!DescentCamera.ownsView(view.camera()) || !view.camera().isThirdPerson()
                    || !DescentClientState.enabled || !DescentClientState.attitudeValid || !ShipAttitudeClient.isPrimed()
                    || !freeHull(pilot)) return false;
            var attitude = ShipAttitudeClient.get();
            var inventory = DescentPlayerData.get(pilot).droneLoadout();
            return draw(matrices, consumers, light, attitude.forward(), attitude.up(), pilot.getStandingEyeHeight(),
                    false, null, inventory::getStack);
        }
        if (!(pilot instanceof GliderObserver remote) || !remote.drmd$showsGlider()
                || (view.camera().getFocusedEntity() == pilot && !view.camera().isThirdPerson())) return false;
        var attitude = remote.drmd$gliderFrame(delta);
        if (attitude == null) return false;
        var forward = OrientationFrame.toWorld(attitude, new Vec3d(0, 0, 1));
        var up = OrientationFrame.toWorld(attitude, new Vec3d(0, 1, 0));
        return draw(matrices, consumers, light, forward, up, pilot.getStandingEyeHeight(),
                pilot.squaredDistanceTo(view.camera().getPos()) > 32 * 32, null, remote::drmd$module);
    }

    static void drawVehicle(MatrixStack matrices, VertexConsumerProvider consumers, int light,
                            Vec3d forward, Vec3d up, boolean distant, PyroShipEntity ship) {
        draw(matrices, consumers, light, forward, up, 0, distant, ship, null);
    }

    private static boolean draw(MatrixStack matrices, VertexConsumerProvider consumers, int light,
                                Vec3d forward, Vec3d up, double eyeHeight, boolean distant, PyroShipEntity ship,
                                IntFunction<ItemStack> inventory) {
        var rotation = ModelOrientation.basisRotation(180f, forward, up);
        if (rotation == null) return false;
        matrices.push();
        try {
            // DescentCamera orbits the standing eye. Rotate the wearable hull about this point
            // even when inverted. A vehicle has its own bottom pivot and physical socket offsets.
            if (ship == null) matrices.translate(0, eyeHeight, 0);
            matrices.multiply(rotation);
            if (ship != null) matrices.translate(0, SolHardpoints.CENTRE_HEIGHT, 0);
            matrices.scale(1, -1, 1);
            var engine = ship != null ? ship.getPropulsionModule() : inventory.apply(4);
            SolGliderModel.draw(matrices, consumers, light, distant, engine);
            // Slot 3 on a wearable hull is reserve cargo, even when it contains a weapon.
            int slots = ship != null && !ship.isPersonalGlider() ? DroneInventory.ORDER.length : 3;
            for (int i = 0; i < slots; i++) {
                var slot = DroneInventory.ORDER[i];
                var stack = ship != null ? ship.getWeaponSlot(slot) : inventory.apply(i);
                SolGliderModel.drawModule(matrices, consumers, light, slot, stack);
            }
            return true;
        } finally {
            matrices.pop();
        }
    }
}
