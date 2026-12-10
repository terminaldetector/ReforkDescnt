package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.DescentPlayerData;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Model-space sockets in blocks, with +X starboard, -Y deck and -Z nose. */
public final class SolHardpoints {
    public static final double CENTRE_HEIGHT = .60;
    public static final double BARREL_LENGTH = .46;
    private static final Vec3d UPPER = new Vec3d(0, -.335, -.10);
    private static final Vec3d LOWER = new Vec3d(0, .315, -.22);
    private static final Vec3d PORT = new Vec3d(-.84, .045, -.16);
    private static final Vec3d STARBOARD = new Vec3d(.84, .045, -.16);
    private static final ShipWeaponSlot[] SLOTS = ShipWeaponSlot.values();
    private SolHardpoints() {}

    public static Vec3d mount(ShipWeaponSlot slot) {
        return switch (slot) {
            case UPPER -> UPPER;
            case LOWER -> LOWER;
            case SIDE_LEFT -> PORT;
            case SIDE_RIGHT -> STARBOARD;
        };
    }

    public static Vec3d muzzle(Vec3d pivot, Vec3d forward, Vec3d up, ShipWeaponSlot slot) {
        Vec3d socket = mount(slot);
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
        for (ShipWeaponSlot slot : SLOTS) {
            if (hull.getWeaponSlot(slot) == held) {
                var data = DescentPlayerData.get(pilot);
                return muzzle(hull.getPos(), data.shipForward(pilot), data.shipUp(pilot), slot);
            }
        }
        return null;
    }
}
