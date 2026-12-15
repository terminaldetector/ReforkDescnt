package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.client.hud.FlightPalette;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.world.bombardment.BombardmentItems.BombBayItem;
import com.terminaldetector.drmd.world.engineer.EngineerTools;
import com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem;
import com.terminaldetector.drmd.world.portal.mirror.PortalGunItem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.item.ItemStack;

/** A single nose socket and optional overhead cassette in the fixed pilot lens.
 * Local Y measures inwards from the sill or roof, +Z points away from the seat.
 * Draw far surfaces first. No world pass, depth clear or separate framebuffer. */
final class SolToolDeck {
    private static final float FOCAL = 519.61524f;
    private static final int BLACK = 0x060c14, RUBBER = 0x111e29, SLATE = 0x304556;
    private static final int STEEL = 0x738c9c, EDGE = 0xbcd0da, COPPER = 0xb66832;
    private static final int BLUE = 0x40c6ff, ORANGE = 0xff912e;
    private static final int[] FACET = {104, 172, 232, 255, 208, 154, 117, 70};
    private static final float[] X = new float[17], Y = new float[17];
    static {
        for (int i = 0; i <= 16; ++i) {
            double a = (i - 4) * Math.PI / 8;
            X[i] = (float)Math.sin(a);
            Y[i] = (float)Math.cos(a);
        }
    }

    private final BufferBuilder buffer;
    private final boolean overhead;
    private final float lift;

    private SolToolDeck(BufferBuilder buffer, boolean overhead, int height) {
        this.buffer = buffer;
        this.overhead = overhead;
        // Keep the nose above the survival hotbar at large GUI scales.
        lift = overhead ? 0 : Math.clamp(600f * 45 / height - 90, 0, 44);
    }

    static void draw(MinecraftClient mc, BufferBuilder buffer, ItemStack stack, boolean pressed, float delta) {
        var deck = new SolToolDeck(buffer, false, mc.getWindow().getScaledHeight());
        var item = stack.getItem();
        float cooldown = mc.player.getItemCooldownManager().getCooldownProgress(item, delta);
        if (item instanceof EngineerTools.MiningLaserItem || item instanceof EngineerTools.TunnelLaserItem) {
            float radius = item == ModWorldBlocks.PILOT_DRILL_LASER ? 14
                    : item instanceof EngineerTools.TunnelLaserItem ? 29 : 22;
            deck.drill(radius, rotor(mc.player.age, delta, pressed), pressed);
        } else if (item instanceof PortalProjectorItem || item instanceof PortalGunItem) {
            deck.projector(cooldown);
        } else if (item instanceof DescentWeaponItem weapon && weapon.gravityMode() != null) {
            float load = WeaponLoadState.get(mc.player.getId());
            if ("gravity_rail".equals(weapon.getDef().behavior)) {
                float time = mc.player.age % 1200 + delta;
                deck.gravityRail(time, load, pressed, WeaponLoadState.capturePulse(mc.player.getId(), delta));
            } else deck.grip(weapon.getDef().behavior, load, pressed);
        } else {
            deck.repair(pressed);
        }
    }

    static void cassette(MinecraftClient mc, BufferBuilder buffer, ItemStack stack, float delta) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BombBayItem bay) || !bay.getOrdnance().cluster) return;
        var deck = new SolToolDeck(buffer, true, mc.getWindow().getScaledHeight());
        float cooldown = mc.player.getItemCooldownManager().getCooldownProgress(bay, delta);
        int accent = switch (bay.getOrdnance()) {
            case CLUSTER -> FlightPalette.current().primary();
            case HEAVY_CLUSTER -> ORANGE;
            default -> bay.getOrdnance().trailColor;
        };
        deck.magazine(stack.getCount(), bay.getOrdnance().heavyCluster, accent, cooldown);
    }

    private void vertex(float x, float y, float z, int color) {
        float offset = overhead ? 310 - y : y - 300 + lift;
        buffer.vertex(x, offset, -FOCAL - z).color(color | 0xff000000);
    }

    private static int tone(int color, int level) {
        return ((color & 0xff00ff) * level >>> 8 & 0xff00ff)
                | ((color & 0xff00) * level >>> 8 & 0xff00);
    }

    /** Extrude one edge of a plate between two Z stations, optionally swept inwards. */
    private void plate(float x0, float y0, float x1, float y1, float front, float back,
                       float dx, float dy, int tip, int root) {
        vertex(x0, y0, front, tip);
        vertex(x1, y1, front, tip);
        vertex(x1 + dx, y1 + dy, back, root);
        vertex(x0 + dx, y0 + dy, back, root);
    }

    private void rail(float x0, float x1, float height, float front, float back, int far, int near) {
        plate(x0, height, x1, height, front, back, 0, 0, far, near);
    }

    /** Visible half of a turned part. Adjacent radii may differ to create a bevel or taper. */
    private void spindle(float center, float y, float far, float near, float r0, float r1, int metal) {
        for (int i = 0; i < 8; i++) {
            int lit = tone(metal, FACET[i]);
            int dark = tone(metal, FACET[i] * 4 / 5);
            vertex(center + r0 * X[i], y + r0 * Y[i], far, lit);
            vertex(center + r0 * X[i+1], y + r0 * Y[i+1], far, lit);
            vertex(center + r1 * X[i+1], y + r1 * Y[i+1], near, dark);
            vertex(center + r1 * X[i], y + r1 * Y[i], near, dark);
        }
    }

    /** A rotor is only advanced by the local camera, using tick time so pauses and
     * repeated views of the same frame can't wind the bit forward. */
    private static float phase, speed;
    private static double previous;
    private static float rotor(int age, float delta, boolean pressed) {
        double now = age + (double)delta;
        double elapsed = now - previous;
        previous = now;
        if (elapsed < 0 || elapsed > 6) {
            speed = 0;
            elapsed = 0;
        }
        float target = pressed ? .59f : 0;
        speed += (target - speed) * (float)(1 - Math.exp(-elapsed * .48));
        phase = (phase + speed * (float)elapsed) % (float)(Math.PI * 2);
        return phase;
    }

    private void drill(float radius, float rotation, boolean pressed) {
        boolean narrow = radius < 17;
        int light = narrow ? BLUE : radius > 25 ? 0xff6531 : 0xffc446;
        float far = (narrow ? 402 : 365) + (pressed ? 9 : 0);
        float root = 146;
        // Stepped tungsten point, twin helical flutes and a black socket behind the cutter.
        spindle(0, 30, far + 17, far, 2, 9, EDGE);
        for (int i = 0; i < 20; i++) {
            float t0 = i / 20f, t1 = (i + 1) / 20f;
            float z0 = far + (root-far)*t0, z1 = far + (root-far)*t1;
            float r0 = 9 + (radius-9) * Math.min(1, 2*t0);
            float r1 = 9 + (radius-9) * Math.min(1, 2*t1);
            spindle(0, 30, z0, z1, r0, r1, i % 5 == 0 ? STEEL : SLATE);
            for (int j = 0; j < 2; j++) {
                float angle = rotation + i * .41f + j * (float)Math.PI;
                if (Math.cos(angle + .205f) <= 0) continue;
                float x0 = (float)Math.sin(angle) * (r0+3), y0 = (float)Math.cos(angle) * (r0+3);
                float x1 = (float)Math.sin(angle+.41f) * (r1+3), y1 = (float)Math.cos(angle+.41f) * (r1+3);
                // Fan the trailing edge of each tooth towards the spindle.
                vertex(x0, 30+y0, z0, EDGE);
                vertex(x1, 30+y1, z1, STEEL);
                vertex(x1*.76f, 30+y1*.76f, z1-3, COPPER);
                vertex(x0*.76f, 30+y0*.76f, z0-3, light);
            }
        }
        spindle(0, 30, 157, 137, radius+2, 30, BLACK);
        spindle(0, 30, 150, 143, radius+3, radius+3, light);
        spindle(0, 30, 136, 117, 31, 31, STEEL);
        spindle(0, 30, 131, 124, 32, 32, BLACK);
        housing(STEEL, light, pressed);
    }

    /** Twin vanes with recessed live rails. Pulses travel up the windings to the two tips. */
    private void gravityRail(float t, float load, boolean pressed, float surge) {
        float charge = load > 0 ? .65f + .35f * load : pressed ? .4f : 0;
        float gap = 31 - 7 * charge;
        spindle(0, 24, 269, 100, 8, 24, BLACK);
        for (int i = 0; i < 8; ++i) {
            float z = 260 - 17 * i, radius = 12 + 1.6f * i;
            int lit = SolRailField.winding(t, i, charge);
            spindle(0, 24, z, z - 12, radius, radius + 2, i % 2 == 0 ? SLATE : STEEL);
            spindle(0, 24, z - 12, z - 17, radius, radius, lit);
        }
        for (int s = -1; s <= 1; s += 2) {
            float root = s * 25, tip = s * gap;
            plate(root-10, 50, root+10, 50, 262, 107, s*6, -15, STEEL, RUBBER);
            plate(root-s*10, 50, root-s*10, 20, 262, 107, s*6, -15, SLATE, BLACK);
            plate(root-s*8, 51, root-s*4, 51, 261, 112, s*6, -15, 0xac8bff, 0x385fb3);
            for (int i = 0; i < 6; ++i) {
                float x = root + s*i, y = 52 - i*2.4f, z = 249 - i*21;
                plate(x, y, x+s*12, y-3, z, z-15, s, -2, SLATE, BLACK);
                plate(x, y, x+s*9, y-2, z, z-3, 0, 0, SolRailField.winding(t,i+1,charge), STEEL);
            }
            // Conductive shoes remain in contact with the field as the jaws close.
            float shift = root - tip - s*6;
            plate(tip, 79, tip+s*10, 79, 335, 260, shift, -28, EDGE, SLATE);
            plate(tip+s*10, 79, tip+s*16, 70, 335, 260, shift, -28, STEEL, RUBBER);
            plate(tip, 79, tip, 49, 335, 260, shift, -28, 0x495995, BLACK);
            plate(tip, 72, tip, 62, 332, 281, shift*.7f, -19, 0xe7fcff, 0x7954ed);
            plate(tip+s*2, 80, tip+s*6, 80, 329, 270, shift*.86f, -24, 0x8efcff, 0xb451ff);
        }
        housing(SLATE, charge > 0 ? 0x86fcff : 0xb18aff, charge > 0);
        SolRailField.draw(buffer, lift, gap, t, charge, surge);
    }

    private void grip(String type, float load, boolean pressed) {
        int light = "gravity_swarm".equals(type) ? BLUE : 0x59ffbd;
        float close = Math.max(pressed ? .4f : 0, load);
        float gap = 29 - close * 12;
        spindle(0, 23, 228, 124, 10, 17, RUBBER);
        for (int i = 0; i < 5; i++) {
            float z = 210 - i*15, radius = 13+i;
            spindle(0, 23, z, z-10, radius, radius, i < 5 * close ? light : COPPER);
        }
        for (int s = -1; s <= 1; s += 2) {
            float fork = 223;
            // Two mechanical jaws and their captive illuminated contact shoes.
            plate(s*(gap-8), 47, s*(gap+5), 47, 295, fork, s*(26-gap), -9, STEEL, SLATE);
            plate(s*(gap-8), 47, s*(gap-8), 30, 295, fork, s*(26-gap), -9, RUBBER, BLACK);
            plate(s*(gap-8), 43, s*(gap-8), 35, 289, fork, s*(26-gap), -9, light, light);
            rail(s*18, s*34, 38, fork, 104, STEEL, SLATE);
            plate(s*18, 38, s*18, 13, fork, 115, 0, 0, RUBBER, BLACK);
            rail(s*19, s*22, 38, fork-5, 119, light, tone(light, 146));
            for (int i = 0; i < 4; i++)
                rail(s*24, s*35, 40, 217-i*19, 211-i*19, SLATE, BLACK);
        }
        housing(SLATE, light, close > 0);
    }

    private void projector(float cooldown) {
        float kick = 14 * cooldown;
        spindle(0, 31, 265-kick, 120, 20, 24, RUBBER);
        spindle(0, 31, 248-kick, 232-kick, 22, 22, EDGE);
        for (int s = -1; s <= 1; s += 2) {
            int accent = s < 0 ? BLUE : ORANGE;
            plate(s*19, 52, s*31, 52, 283-kick, 183, s*9, -13, EDGE, STEEL);
            plate(s*19, 52, s*19, 30, 283-kick, 183, s*9, -13, SLATE, BLACK);
            plate(s*19, 47, s*19, 39, 277-kick, 183, s*9, -13, accent, accent);
            rail(s*26, s*41, 39, 191, 111, EDGE, STEEL);
            rail(s*28, s*33, 39, 183, 121, accent, accent);
            rail(s*2, s*7, 53, 223-kick, 120, accent, tone(accent, 153));
        }
        housing(0xdcebf0, cooldown > 0 ? EDGE : BLUE, cooldown > 0);
    }

    private void repair(boolean pressed) {
        spindle(0, 26, 256, 117, 12, 25, SLATE);
        for (int i = 0; i < 6; ++i) {
            float z = 233 - 17*i, r = 17 + i;
            spindle(0, 26, z, z-8, r, r, pressed || i == 5 ? 0x74ff95 : STEEL);
        }
        housing(STEEL, 0x74ff95, pressed);
    }

    private void housing(int shell, int accent, boolean active) {
        // Socket common to all four heads. Its rear is hidden by the instrument sill.
        rail(-35,35,35,119,-150,RUBBER,BLACK);
        spindle(0, 24, 122, 109, 36, 40, shell);
        spindle(0, 24, 109, 100, 40, 40, BLACK);
        spindle(0, 24, 100, 90, 40, 42, accent);
        spindle(0, 24, 90, -25, 42, 48, shell);
        for (int s = -1; s <= 1; s += 2) {
            plate(s*33, 48, s*45, 37, 109, -40, s*7, -21, STEEL, RUBBER);
            plate(s*45, 37, s*45, 9, 109, -40, s*7, -21, SLATE, BLACK);
            plate(s*34, 46, s*38, 42, 96, -23, s*7, -21, accent, tone(accent, 112));
            plate(s*12, 65, s*21, 60, 77, -54, s*5, -23, SLATE, RUBBER);
            plate(s*18, 62, s*20, 61, 74, -30, s*4, -17, EDGE, STEEL);
        }
        rail(-12,12,66,76,-123,RUBBER,BLACK);
        for (int i = 0; i < 3; i++) {
            float z = -1 - i*13;
            rail(-11,11,68,z,z-8,SLATE,BLACK);
        }
        for (int i = 0; i < 4; i++) {
            float z = 65 - i*14;
            int color = active || i == 0 ? accent : SLATE;
            rail(-8,8,67,z,z-7,color,tone(color,175));
        }
    }

    private void magazine(int count, boolean heavy, int accent, float cooldown) {
        // At most 7% of the view height. Recess a tray on an actual drop cooldown.
        float open = (float)Math.sin(Math.PI * cooldown);
        int cells = heavy ? 4 : 6;
        float spacing = heavy ? 27 : 19;
        rail(-66,66,8,49,-32,RUBBER,BLACK);
        rail(-58,58,21,49,-5,STEEL,RUBBER);
        rail(-58,58,19,46,-5,BLACK,SLATE);
        for (int i = 0; i < cells; i++) {
            float x = (i - (cells - 1)*.5f) * spacing;
            float reach = 39 - (i % 2 == 0 ? 13 : 9) * open;
            float radius = heavy ? 11 : 8;
            int lamp = i < count ? accent : SLATE;
            spindle(x,11,reach,-3,radius,radius,STEEL);
            spindle(x,11,reach-5,reach-10,radius+.4f,radius+.4f,lamp);
            rail(x-2,x+2,11+radius,reach-13,0,lamp,tone(lamp,115));
        }
        for (int s = -1; s <= 1; s += 2) {
            plate(s*56,21,s*65,17,49,-9,s*7,-3,EDGE,SLATE);
            plate(s*65,17,s*65,-5,49,-9,s*7,-3,SLATE,BLACK);
            plate(s*58,20,s*61,19,44,-8,s*6,-3,accent,accent);
        }
        rail(-57,57,24,48,44,STEEL,SLATE);
        rail(-57,57,24,44,40,BLACK,SLATE);
    }
}
