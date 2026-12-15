package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;

/** One interpolation history per observed entity. Zero is reserved for a hidden glider. */
public final class GliderFrames {
    private long packed;
    private int started, lastSeen;
    private Quat from, to;

    public static long pack(Quat q) {
        // Canonicalise q and -q even at an exact half turn (w = +/-0).
        double leading = q.w() != 0 ? q.w() : q.x() != 0 ? q.x() : q.y() != 0 ? q.y() : q.z();
        double scale = leading < 0 ? -32767.0 : 32767.0;
        long bits = (Math.round(q.x() * scale) & 0xffffL) << 48
                | (Math.round(q.y() * scale) & 0xffffL) << 32
                | (Math.round(q.z() * scale) & 0xffffL) << 16
                | (Math.round(q.w() * scale) & 0xffffL);
        return bits == 0 ? 32767L : bits;
    }

    public static Quat unpack(long bits) {
        return new Quat((short)(bits >>> 48), (short)(bits >>> 32),
                (short)(bits >>> 16), (short)bits).normalized();
    }

    public void reset() { packed = 0; from = to = null; }

    /** Keep the last sample time separate from the last change time. An idle but
     * continuously visible player should ease into the next turn, not snap. */
    public Quat sample(long bits, int age, float delta) {
        if (bits == 0) {
            reset();
            return Quat.IDENTITY;
        }
        boolean discontinuity = packed == 0 || age < lastSeen || age - lastSeen > 8;
        lastSeen = age;
        if (bits != packed || discontinuity) {
            var next = bits == packed ? to : unpack(bits);
            from = discontinuity ? next : at(age, 0);
            to = next;
            packed = bits;
            started = age;
        }
        return at(age, delta);
    }

    private Quat at(int age, float delta) {
        int elapsed = age - started;
        if (from == to || elapsed >= 2) return to;
        double t = (elapsed + delta) * .5;
        return t <= 0 ? from : t >= 1 ? to : ImmPtlQuaternions.interpolate(from, to, t);
    }
}
