package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.entity.SolHardpoints;
import com.terminaldetector.drmd.flight.GliderObserver;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.inventory.DroneLoadout;
import com.terminaldetector.drmd.physics.OrientationFrame;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Piggyback on vanilla tracking including late joins, range changes and respawns. */
@Mixin(PlayerEntity.class)
public abstract class GliderObserverMixin implements GliderObserver {
    @Unique private static final TrackedData<Long> DRMD_FRAME =
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.LONG);
    @Unique private static final List<TrackedData<ItemStack>> DRMD_MODULES = List.of(
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK),
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK),
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK),
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK),
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK),
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK),
            DataTracker.registerData(PlayerEntity.class, TrackedDataHandlerRegistry.ITEM_STACK));
    @Unique private long drmd$lastFrame;
    @Unique private boolean drmd$mountedModules;
    @Unique private int drmd$receivedAt;
    @Unique private Quat drmd$from, drmd$to;

    @Inject(method="initDataTracker", at=@At("RETURN"))
    private void drmd$gliderData(DataTracker.Builder builder, CallbackInfo ci) {
        builder.add(DRMD_FRAME, 0L);
        for (var module : DRMD_MODULES) builder.add(module, ItemStack.EMPTY);
    }

    @Override public void drmd$publishGlider(DescentPlayerData pilot) {
        var player = (PlayerEntity)(Object)this;
        var tracker = player.getDataTracker();
        boolean visible = pilot.isEnabled() && player.isAlive()
                && !player.isSpectator() && !player.isInvisible() && !player.isSleeping()
                && player instanceof net.minecraft.server.network.ServerPlayerEntity serverPilot
                && !com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(serverPilot);
        boolean show = visible && !pilot.isGliderParked() && !player.hasVehicle();
        boolean mounted = visible && player.getVehicle() instanceof PyroShipEntity ship
                && ship.isSolGlider() && ship.getFirstPassenger() == player;
        if (!show && !mounted && !drmd$mountedModules && tracker.get(DRMD_FRAME) == 0) return;
        drmd$mountedModules = mounted;
        long frame = 0;
        if (show) {
            Quat rotation = pilot.shipOrientation();
            if (!pilot.hasShipAttitude()) {
                var forward = player.getRotationVec(1);
                rotation = OrientationFrame.decode(forward, ShipAttitude.levelUpOf(forward)).orElse(Quat.IDENTITY);
            }
            frame = PyroShipEntity.packFrame(rotation);
        }
        if (tracker.get(DRMD_FRAME) != frame) tracker.set(DRMD_FRAME, frame);
        var rack = mounted ? DroneLoadout.of(player) : pilot.droneLoadout();
        for (int i = 0; i < DRMD_MODULES.size(); i++) {
            var key = DRMD_MODULES.get(i);
            // Mounted inventory already travels with the hull. Only temporary fallback
            // equipment needs a pilot silhouette there. Never send components or cargo.
            ItemStack equipment = show || (mounted && i < 4 && rack.getStack(i).isEmpty())
                    ? SolHardpoints.displayed(player, rack, i) : ItemStack.EMPTY;
            if (tracker.get(key).getItem() != equipment.getItem())
                tracker.set(key, equipment.isEmpty() ? ItemStack.EMPTY : new ItemStack(equipment.getItem()));
        }
    }

    @Override public boolean drmd$showsGlider() {
        var active = ((PlayerEntity)(Object)this).getDataTracker().get(DRMD_FRAME) != 0;
        if (!active) drmd$lastFrame = 0;
        return active;
    }

    @Override public Quat drmd$gliderFrame(float tickDelta) {
        var p = (PlayerEntity)(Object)this;
        long frame = p.getDataTracker().get(DRMD_FRAME);
        if (frame == 0) return Quat.IDENTITY;
        if (frame != drmd$lastFrame) {
            var next = PyroShipEntity.unpackFrame(frame);
            drmd$from = drmd$lastFrame == 0 || p.age - drmd$receivedAt > 8 ? next : drmd$interpolated(p.age, 0);
            drmd$to = next;
            drmd$receivedAt = p.age;
            drmd$lastFrame = frame;
        }
        return drmd$interpolated(p.age, tickDelta);
    }

    @Unique private Quat drmd$interpolated(int age, float delta) {
        double t = (age - drmd$receivedAt + delta) / 2.0;
        return t >= 1 ? drmd$to : ImmPtlQuaternions.interpolate(drmd$from, drmd$to, Math.max(0,t));
    }

    @Override public ItemStack drmd$module(int index) {
        if (index < 0 || index >= DRMD_MODULES.size()) return ItemStack.EMPTY;
        return ((PlayerEntity)(Object)this).getDataTracker().get(DRMD_MODULES.get(index));
    }
}
