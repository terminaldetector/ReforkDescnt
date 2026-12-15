package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.item.ItemStack;

/** Two hardpoint fairings in the console's 60° lens. Local y is height above the sill,
 * z runs towards the nose. The rear faces continue past the edge of the viewport. */
final class SolSideMounts {
    private static final float FOCAL = 519.61524f;
    private static final int DARK = 0x070e16;
    private final BufferBuilder buffer;
    private final float half, span;
    private final int side;
    private final float kick;
    private final boolean upper;

    private SolSideMounts(BufferBuilder buffer, float aspect, float available, int side, boolean upper, float cooldown) {
        this.buffer = buffer;
        this.side = side;
        this.upper = upper;
        half = 300 * aspect;
        span = Math.min(1, available / .145f);
        kick = cooldown < .6f ? 0 : (float)Math.sin((1 - cooldown) * Math.PI * 2.5) * 9;
    }

    static void draw(MinecraftClient mc, BufferBuilder buffer, ItemStack stack, float delta, int side, boolean upper) {
        if (!(stack.getItem() instanceof DescentWeaponItem gun)) return;
        int width = mc.getWindow().getScaledWidth(), height = mc.getWindow().getScaledHeight();
        float available = .5f - (mc.player.getOffHandStack().isEmpty() ? 98f : 124f) / width;
        float cooldown = mc.player.getItemCooldownManager().getCooldownProgress(stack.getItem(), delta);
        var mesh = new SolSideMounts(buffer, (float)width / height, Math.max(0, available), side, upper, cooldown);
        mesh.fairing(gun.getDef().behavior);
    }

    private void v(float x,float y,float z,int rgb) {
        // Squeeze towards the outer edge only when a narrow GUI leaves the offhand slot exposed.
        float sx = 1 - x*.002f*span + (1-span)*z/FOCAL;
        // Lower fairings normally extend below the frame. Shorten the upper
        // row's rear return so that a second projectile can pass beneath it.
        float railHeight = upper ? Math.max(-6f, y) * .84f + 105 * (1 + z/FOCAL) : y;
        buffer.vertex(side*half*sx,railHeight-300,-FOCAL-z).color(0xff000000 | rgb);
    }

    /** Extrude an edge down the rail, gradient from the horizon to the seat. */
    private void strip(float x0,float y0,float x1,float y1,float far,float near,int front,int rear) {
        v(x0,y0,far,front); v(x1,y1,far,front);
        v(x1,y1,near,rear); v(x0,y0,near,rear);
    }

    private void fairing(String type) {
        int primary = switch (type) {
            case "laser_pulse", "phoenix" -> 0xff7232;
            case "fusion", "laser_prism" -> 0xc084ff;
            case "plasma", "bfg" -> 0x67ffac;
            case "quad_laser", "helix" -> 0x5baaff;
            case "mega_laser", "beam_lance" -> 0xff4d66;
            case "gauss", "omega" -> 0x7cf7ff;
            case "gatling", "vulcan" -> 0xffd262;
            default -> DescentConfig.hudPrimary;
        };
        int secondary = kick > 4 ? 0xffffff : DescentConfig.hudSecondary;
        boolean reinforced = switch (type) {
            case "fusion", "mega_laser", "beam_lance", "bfg", "gauss" -> true;
            default -> false;
        };
        boolean rotary = type.equals("vulcan") || type.equals("gatling");
        boolean dual = rotary || type.equals("quad_laser") || type.equals("helix") || type.equals("spread");
        boolean fork = type.equals("laser_prism") || type.equals("omega") || type.equals("plasma");
        float tip = (reinforced ? 153 : dual ? 138 : 124) - kick;
        // Recessed inner brace reaches the bottom sill, under the cut-away side panel.
        if (!upper) {
            strip(25,1,52,-20,84,-36,0x364650,0x16202d);
            strip(52,-20,52,-48,84,-36,0x131f2c,DARK);
            strip(45,-14,47,-16,77,15,0x697b83,0x233947);
        } else {
            strip(-30,-5,34,-5,82,-32,0x253544,DARK);
        }
        // Projecting cap. A fork leaves a channel between the two slips.
        strip(-30,15,14,15,tip,86,0x657786,0x233545);
        strip(14,15,23,7,tip,86,0x425363,0x1b2c39);
        strip(23,7,23,-16,tip,86,0x213240,DARK);
        strip(-29,15,-11,15,tip-2,93,0x1c2937,DARK);
        strip(-8,15,8,15,tip-2,93,0x223949,DARK);
        if (dual) {
            int count = rotary ? 3 : 2;
            for (int i = 0; i < count; ++i) {
                float x = 4-i*(rotary ? 13 : 22);
                strip(x-5,17,x,21,tip,91,0xa0b9c6,0x2d495e);
                strip(x,21,x+5,17,tip,91,0x536377,0x16212b);
                strip(x-2,20,x+2,20,tip-4,108,primary,primary);
            }
        } else if (fork) {
            strip(-17,15,-5,15,tip,84,DARK,DARK);
            strip(-20,18,-16,18,tip+7,95,primary,primary);
            strip(-4,18,0,18,tip+7,95,primary,primary);
        } else if (reinforced) {
            for (int n = 0; n < 3; n++) {
                float z = tip-5-n*11;
                strip(-32,17,15,17,z,z-6,0x8499af,0x233545);
                strip(15,17,24,8,z,z-6,primary,0x243648);
            }
        }
        strip(9,15,13,15,tip-2,99,secondary,secondary);
        // Stepped steel collar and folded main shell. Painted from the far end towards the eye.
        strip(-46,21,17,21,98,-24,0x405263,0x152230);
        strip(17,21,33,8,98,-24,0x637583,0x293b4a);
        strip(33,8,33,-20,98,-24,0x1d2e3d,DARK);
        strip(33,8,33,6,93,-9,0x607483,0x1d3241);
        strip(-43,22,17,22,97,91,0x80939f,0x374956);
        strip(17,22,33,8,97,91,0x627885,0x283643);
        strip(33,8,33,-16,97,91,0x364659,0x1e2e3b);
        // Two slots recessed into the top plate. Each insert follows the same optical axis.
        strip(-39,21,-20,21,88,4,DARK,0x172635);
        strip(-17,21,11,21,88,-18,DARK,0x111b27);
        strip(5,21,8,21,84,-9,primary,primary);
        strip(10,21,12,21,87,-10,0x667a89,0x384c5d);
        if (dual) strip(-25,21,-22,21,84,8,primary,primary);
        for (int i=0;i<(reinforced ? 5 : 3);i++) {
            float z=81-i*10-kick*.4f;
            strip(-14,21,1,21,z,z-4,i == 0 && kick > 3 ? primary : 0x475867,0x192936);
        }
        strip(20,18,28,12,79,9,0x203142,0x101d2b);
        strip(21,17,24,15,72,16,0x566b7a,0x253b50);
        // Flush running lights on the shaded cheek. No effects, particles or extra world lights.
        for (int i=0;i<3;i++) {
            float z=79-i*12;
            strip(33,1,33,-6,z,z-6,primary,primary);
        }
        strip(-48,24,19,24,22,-27,0x516673,0x13202f);
        strip(19,24,36,9,22,-27,0x667987,0x304253);
        strip(36,9,36,-25,22,-27,0x283b4b,DARK);
        strip(5,24,9,24,17,-18,primary,primary);
        strip(36,2,36,-2,16,-10,secondary,secondary);
    }
}
