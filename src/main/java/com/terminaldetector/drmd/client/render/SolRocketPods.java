package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.client.hud.FlightPalette;
import com.terminaldetector.drmd.weapon.core.DescentRocketFire;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.weapon.projectile.MissileAppearance;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.item.ItemStack;

/** Paired upper side mounts in the Sol console's fixed 60-degree lens. The
 * console has no depth buffer, so each side is painted from the nose aft. */
final class SolRocketPods {
    private static final float FOCAL = 519.61524f;
    private static final int WELL = 0x060d15;
    private static final int STEEL = 0x607687;
    // Lit half of a faceted round, from the roof to the pilot-facing underside.
    private static final float[] X = {-.34f, .17f, .64f, .94f, .98f, .77f, .34f};
    private static final float[] Y = {.94f, .98f, .77f, .34f, -.17f, -.64f, -.94f};
    private static final int[] LIGHT = {220, 255, 202, 146, 90, 55};

    private final BufferBuilder buffer;
    private final MissileAppearance type;
    private final float half, span, ready, kick, open, slide, time;
    private final int accent, lamp, side;
    private final boolean upper;

    static MissileAppearance profile(ItemStack rocket) {
        if (rocket.isEmpty() || !(rocket.getItem() instanceof DescentWeaponItem item)
                || !"rocket".equals(item.getDef().category)) return null;
        var kind = DescentRocketFire.Kind.fromBehavior(item.getDef().behavior);
        return MissileAppearance.valueOf(kind.name());
    }

    /** Draw one physical socket (-1 left, +1 right), using its own equipped item. */
    static void draw(MinecraftClient mc, BufferBuilder buffer, ItemStack rocket, float tickDelta, int side, boolean upper) {
        var type = profile(rocket);
        if (type == null || (side != -1 && side != 1)) return;
        var window = mc.getWindow();
        float cooldown = mc.player.getItemCooldownManager().getCooldownProgress(rocket.getItem(), tickDelta);
        var pod = new SolRocketPods(buffer, type, (float)window.getScaledWidth() / window.getScaledHeight(),
                1 - cooldown, mc.player.age % 40 + tickDelta, side, upper);
        pod.cradle();
        pod.round();
        pod.shroud();
    }

    private SolRocketPods(BufferBuilder buffer, MissileAppearance type, float aspect, float ready, float time, int side, boolean upper) {
        this.buffer = buffer;
        this.type = type;
        this.time = time;
        this.side = side;
        this.upper = upper;
        half = 300 * aspect;
        span = Math.min(1, half / 500);
        this.ready = ready;
        // Driven by the acknowledged cooldown even after switching banks.
        kick = 13 * smooth(0, .06f, ready) * (1 - smooth(.06f, .34f, ready));
        open = smooth(0, .10f, ready) * (1 - smooth(.70f, .97f, ready));
        slide = 145 * (1 - smooth(.16f, .86f, ready));
        accent = type.rgb();
        int brightness = 205 + (int)(50 * Math.cos(time * Math.PI / 20));
        lamp = shade(accent, brightness);
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3 - t * 2);
    }

    private static int shade(int rgb, int intensity) {
        return ((rgb & 0xff00ff) * intensity >>> 8 & 0xff00ff)
                | ((rgb & 0xff00) * intensity >>> 8 & 0xff00);
    }

    private void v(float x, float y, float z, int rgb) {
        // Keep the same projected width on ultrawide, compress on narrow windows.
        float px = half - x * span + (half - 500 * span) * z / FOCAL;
        if (!upper) y -= 84 * (1 + z/FOCAL);
        buffer.vertex(side * px, y - 300, -FOCAL - z).color(rgb | 0xff000000);
    }

    private void rail(float x0, float y0, float x1, float y1, float far, float near, int front, int back) {
        v(x0,y0,far,front); v(x1,y1,far,front);
        v(x1,y1,near,back); v(x0,y0,near,back);
    }

    private void cradle() {
        // Dark suspended shoe, folded plate below the rail and the exposed slide.
        rail(-50,78,24,78,90,-18,0x263948,WELL);
        rail(24,78,35,84,90,-18,0x192938,WELL);
        rail(35,84,35,98,90,-18,0x293d50,0x101c27);
        rail(35,98,27,104,90,-18,0x8196a4,0x304053);
        rail(-42,104,27,104,90,-18,0x3c5365,0x13202e);
        rail(-17,104,24,104,89,5,WELL,0x121e28);
        rail(35,86,35,96,83,17,WELL,0x111d28);
        rail(35,97,35,98,87,14,STEEL,0x314354);
        int trim = FlightPalette.current().secondary();
        for (int i = 0; i < 6; ++i) {
            int light = i + 1 <= ready * 6 ? trim : 0x263847;
            float z = 27 + 10 * i;
            rail(35,88,35,94,z,z-6,light,shade(light,185));
        }
        rail(21,105,27,105,98-kick,18,0x8ea5b2,0x354857);
        rail(27,105,27,101,98-kick,18,0x485f75,WELL);
        rail(23,105,25,105,92-kick,22,accent,shade(accent,105));
    }

    private void round() {
        float radius = 11 * type.width();
        boolean heavy = type.width() > 1.15f;
        float nose = switch (type) {
            case MERCURY -> 163;
            case MEGA, HEAVY, EARTHSHAKER -> 133;
            case GUIDED, HOMING -> 141;
            default -> 149;
        };
        int alloy = heavy ? 0x99a6ae : 0xd0d8dc;
        switch (type) {
            case GUIDED, HOMING -> {
                // Glass cap, optical rim and recessed instrument collar.
                ring(nose,0,nose-7,radius*.63f,lamp);
                ring(nose-7,radius*.63f,nose-13,radius*.84f,0x28495d);
                ring(nose-13,radius*.84f,118,radius,alloy);
            }
            case MEGA, HEAVY, EARTHSHAKER -> {
                ring(nose,radius*.28f,125,radius*.88f,accent);
                ring(125,radius*.88f,118,radius,0x526981);
            }
            default -> ring(nose,0,118,radius,type == MissileAppearance.FLASH ? accent : alloy);
        }
        ring(118,radius,114,radius,WELL);
        ring(114,radius,105,radius,accent);
        ring(105,radius,102,radius,0x37485a);
        ring(102,radius,79,radius,alloy);
        // Paired bands on the dual rack, a wider collar on the segmented shells.
        boolean segmented = type == MissileAppearance.SMART || type == MissileAppearance.EARTHSHAKER;
        ring(79,radius,74,radius,segmented ? WELL : accent);
        ring(74,radius,69,radius,segmented ? accent : alloy);
        ring(69,radius,64,radius,type == MissileAppearance.DUAL ? accent : STEEL);
        ring(64,radius,15,radius,0x8395a2);
        if (slide < 50) {
            float lift = 1 - smooth(0,50,slide);
            float y = 112 + radius*.8f;
            switch (type) {
                case SMART, EARTHSHAKER -> {
                    for (int i=0; i<3; ++i) {
                        fin(y,(10 + i * 3)*lift,99-i*15,14,6);
                    }
                }
                case GUIDED, HOMING -> {
                    fin(y,14*lift,87,38,8);
                    // Moving telemetry tick in the recessed side of the vane.
                    float scan = 62 + (float)Math.sin(time*Math.PI/20)*7;
                    rail(9,y+4*lift,9,y+10*lift,scan+3,scan-3,0xddffff,lamp);
                }
                case DUAL -> {
                    fin(y,12*lift,93,22,10);
                    fin(y,12*lift,69,22,10);
                }
                case MEGA, HEAVY -> fin(y,10*lift,90,43,12);
                case MERCURY -> fin(y,23*lift,104,57,47);
                default -> fin(y,15*lift,87,40,25);
            }
        }
    }

    private void fin(float y, float lift, float z, float length, float sweep) {
        float rear = z - length;
        v(9,y,z,STEEL); v(9,y+lift,z-sweep,0x8da6b9);
        v(9,y+lift,rear,0x475a6b); v(9,y,rear,0x182533);
        rail(5,y+lift,9,y+lift,z-sweep,rear,accent,lamp);
    }

    /** Feed the new round through the opening as the cooldown completes.
     * Clip the tapered sections at the lip, so the tail never pokes into the cabin. */
    private void ring(float far, float r0, float near, float r1, int rgb) {
        far -= slide;
        near -= slide;
        float lip = 27 - kick;
        if (far <= lip) return;
        if (near < lip) {
            r1 = r0 + (r1-r0)*(far-lip)/(far-near);
            near = lip;
        }
        for (int i=0; i<LIGHT.length; i++) {
            int c = shade(rgb, LIGHT[i]);
            v(6+X[i]*r0,112+Y[i]*r0,far,c);
            v(6+X[i+1]*r0,112+Y[i+1]*r0,far,c);
            v(6+X[i+1]*r1,112+Y[i+1]*r1,near,c);
            v(6+X[i]*r1,112+Y[i]*r1,near,c);
        }
    }

    private void shroud() {
        float front = 30 - kick, top = 133 - 8*open, bevel = 20 - 6*open;
        // Split collar slides back after each shot. Its status line uses the
        // same colour as the projectile and the inventory item.
        rail(-44,top,bevel,top,front,-28,0x496075,0x172535);
        rail(bevel,top,31,top-10,front,-28,0x748a99,0x233445);
        rail(31,top-10,31,101,front,-28,0x26394a,WELL);
        rail(-11,top,bevel,top,front,front-4,0x99aeba,STEEL);
        rail(bevel,top,31,top-10,front,front-4,0x8fa5b7,0x42536a);
        rail(31,top-10,31,101,front,front-4,STEEL,0x344751);
        rail(0,top,5,top,front-6,-15,lamp,accent);
        rail(31,top-13,31,top-16,front-6,-10,lamp,shade(lamp,110));
        if (type.width() > 1.15f) {
            // Reinforced cheeks frame the larger rounds.
            rail(31,top-9,37,top-13,front+6,-18,0x72838d,0x324250);
            rail(37,top-13,37,98,front+6,-18,0x3e5262,0x121c25);
            for (int i=0; i<3; ++i) {
                float z = front+2-i*10;
                v(37,top-14,z,accent); v(37,top-14,z-6,accent);
                v(37,101,z-2,lamp); v(37,101,z+4,lamp);
            }
        }
        for (int i = 0; i < 3; ++i) {
            float z = front-8-i*8;
            rail(8,top,bevel-1,top,z,z-5,WELL,0x304053);
        }
    }
}
