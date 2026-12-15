package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.flight.AcceleratorModuleItem;
import com.terminaldetector.drmd.inventory.DroneArsenal;
import com.terminaldetector.drmd.inventory.DroneInventory;
import com.terminaldetector.drmd.inventory.DroneSlot;
import com.terminaldetector.drmd.inventory.FlightRack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;

/** Model-space sockets in blocks, with +X starboard, -Y deck and -Z nose. */
public final class SolHardpoints {
    public static final double CENTRE_HEIGHT = .60;
    public static final double BARREL_LENGTH = .46;
    private static final Vec3d UPPER = new Vec3d(0, -.335, -.10);
    private static final Vec3d LOWER = new Vec3d(0, .315, -.22);
    private static final Vec3d PORT = new Vec3d(-.84, .045, -.16);
    private static final Vec3d STARBOARD = new Vec3d(.84, .045, -.16);
    // Two independent mounts straddle each original side rail.
    private static final Vec3d PORT_BOTTOM = PORT.add(-.07, .105, 0);
    private static final Vec3d PORT_TOP = PORT.add(-.07, -.105, 0);
    private static final Vec3d STARBOARD_BOTTOM = STARBOARD.add(.07, .105, 0);
    private static final Vec3d STARBOARD_TOP = STARBOARD.add(.07, -.105, 0);
    private SolHardpoints() {}

    /** An outfit is resolved only for the owner and on the server. An uninstalled item in the
     * pilot's hand may supply multiple controls, but has exactly one visible sector. */
    public static ItemStack displayed(PlayerEntity pilot, Inventory rack, int bank) {
        var stack = rack.getStack(bank);
        if (bank == 4) return stack.getItem() instanceof AcceleratorModuleItem ? stack : ItemStack.EMPTY;
        if (!stack.isEmpty()) return DroneArsenal.supported(stack) ? stack : ItemStack.EMPTY;
        if (bank >= 4 || bank < 2 && !rack.getStack(bank + 5).isEmpty()) return ItemStack.EMPTY;
        // A hand item belongs to just its native sector. Reusing the supplied rack avoids
        // reacquiring an inventory adapter once per empty socket on every observation tick.
        var held = pilot.getMainHandStack();
        if (DroneArsenal.sector(held) == bank) return held;
        return bank == FlightRack.UPPER ? FlightRack.first(pilot, FlightRack.UPPER) : ItemStack.EMPTY;
    }

    /** Physical Sol mounts are independent of the historical inventory/NBT storage order. */
    public static Vec3d mount(int bank) {
        return switch (bank) {
            case 0 -> PORT_BOTTOM;
            case 1 -> PORT_TOP;
            case 2 -> LOWER;
            case 3 -> UPPER;
            case 5 -> STARBOARD_BOTTOM;
            case 6 -> STARBOARD_TOP;
            default -> throw new IllegalArgumentException("Unknown Sol bank " + bank);
        };
    }

    public static Vec3d mount(ShipWeaponSlot slot) {
        return switch (slot) {
            case UPPER -> UPPER;
            case LOWER -> LOWER;
            case SIDE_LEFT -> PORT;
            case SIDE_RIGHT -> STARBOARD;
        };
    }

    public static Vec3d muzzle(Vec3d pivot, Vec3d forward, Vec3d up, ShipWeaponSlot slot) {
        return muzzle(pivot, forward, up, mount(slot));
    }

    private static Vec3d muzzle(Vec3d pivot, Vec3d forward, Vec3d up, Vec3d socket) {
        Vec3d right = forward.crossProduct(up).normalize();
        Vec3d deck = right.crossProduct(forward).normalize();
        return pivot.add(right.multiply(socket.x)).add(deck.multiply(CENTRE_HEIGHT - socket.y))
                .add(forward.multiply(BARREL_LENGTH - socket.z));
    }

    /** The arsenal presents the actual hardpoint stack as the pilot's hand for the duration of a shot. */
    public static Vec3d equippedMuzzle(PlayerEntity pilot) {
        if (!(pilot.getVehicle() instanceof PyroShipEntity hull) || !hull.isSolGlider()) return null;
        var held = pilot.getMainHandStack();
        if (held.isEmpty()) return null;
        for (int bank = 0; bank < DroneSlot.COUNT; bank++) {
            if (bank == 4) continue;
            var stack = bank < 4 ? hull.getWeaponSlot(DroneInventory.ORDER[bank]) : hull.getRightModule(bank - 5);
            if (stack == held) {
                var data = DescentPlayerData.get(pilot);
                return muzzle(hull.getPos(), data.shipForward(pilot), data.shipUp(pilot), mount(bank));
            }
        }
        return null;
    }
}
