package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.Vec3d;

/** Input basis only. Never turns the mob's existing velocity, body or camera. */
public record DeckMotor(Quat frame, Vec3d carrier) {
    static Quat align(Quat previous, Vec3 up) {
        // Transport the tangent basis instead of deriving it from a projected
        // world axis, which reverses heading when that axis crosses the pole.
        return PassengerFrame.turn(previous, up, Math.PI);
    }

    public Vec3d input(Vec3d delta) {
        return BoardingSystem.mc(frame.rotate(BoardingSystem.pure(delta)));
    }

    /** Vanilla replaces vertical speed. Do so relative to the material under
     * the mob, retaining both world tangents and the carrier normal once. */
    public Vec3d jump(Vec3d velocity, double strength) {
        var up = BoardingSystem.mc(PassengerFrame.up(frame));
        return velocity.add(up.multiply(strength - velocity.subtract(carrier).dotProduct(up)));
    }

    /** Apply dry drag relative to a deck in an arbitrary gravity direction. */
    static Vec3 damp(Vec3 relative, Vec3 up, double tangent, double normal) {
        return relative.scaled(tangent).plus(up.scaled((normal-tangent)*relative.dot(up)));
    }
}
