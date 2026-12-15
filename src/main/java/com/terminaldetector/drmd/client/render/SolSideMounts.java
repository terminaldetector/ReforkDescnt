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

    // Inboard bevel and shaded return stay visible from the pilot seat. A bright
    // edge separates stacked facets without outlining the entire silhouette.
    private void shell(float x, float w, float y, float bevel, float far, float near, int metal) {
        float a = x - w, b = x + w;
        strip(a,y-bevel,a+bevel,y,far,near,0x4c6274,0x15212e);
        strip(a+bevel,y,b-bevel,y,far,near,metal,0x233442);
        strip(b-bevel,y,b,y-bevel,far,near,0x9eb4bf,0x3d5366);
        strip(b,y-bevel,b,y-2*bevel-3,far,near,0x354a5c,DARK);
        strip(b-bevel-1,y,b-bevel+1,y-1,far,near,0xd7e9f0,0x597082);
    }

    private void optical(float z, int light, boolean pulse) {
        shell(-6,19,18,6,z,85,0x7195a8);
        strip(-13,18,1,18,z,92,DARK,0x182535);
        strip(-9,18,-4,18,z,92,light,light);
        if (pulse) {
            for (int n=0;n<3;n++) {
                float f=z-6-n*11;
                shell(-6,22,21,6,f,f-5,0x8e6653);
                strip(16,14,16,10,f,f-5,light,light);
            }
        } else {
            shell(-6,22,20,7,z-4,z-12,0x8ca1ae);
            strip(-16,20,6,20,z-6,z-9,light,light);
        }
    }

    private void split(String type, float z, int light) {
        boolean fork = switch (type) {
            case "laser_prism", "omega", "plasma", "warp" -> true;
            default -> false;
        };
        boolean helix = type.equals("helix");
        boolean spread = type.equals("spread");
        // Open forks leave sky visible all the way down to the emitter.
        if (fork) {
            shell(-5,10,12,4,z-26,85,0x424e6d);
            strip(-10,12,0,12,z-26,87,light,light);
        }
        for (int s = -1; s <= 1; s+=2) {
            float x=-6+s*(fork || spread ? 19 : 14);
            float tip = z - (s > 0 && helix ? 14 : 0);
            float top = fork ? 25 : 18;
            float width = fork ? 6 : spread ? 8 : 11;
            shell(x,width,top,4,tip,85,0x829cae);
            strip(x-2,top,x+2,top,tip,89,light,light);
            if (fork) {
                strip(x+width,top-5,x+width,top-10,tip-6,91,light,light);
                shell(x,width+2,top+1,4,tip-10,tip-15,0x425872);
            } else {
                shell(x,width+1,top+2,4,tip-4,tip-11,0x607689);
                strip(x-6,top+2,x+6,top+2,tip-6,tip-9,light,light);
            }
        }
        if (spread) {
            shell(-6,8,23,4,z+6,85,0x9f8055);
            strip(-8,23,-4,23,z+3,95,light,light);
        }
    }

    private void coils(float z, int light, boolean narrow) {
        float w = narrow ? 17 : 26;
        shell(-6,w,20,6,z,85,0x4d6370);
        // A sequence of insulated raised hoops exposes the luminous core.
        for (int n=0;n<4;n++) {
            float f=z-3-n*12;
            strip(-14,20,2,20,f,f-12,light,light);
            strip(w-6,14,w-6,9,f,f-12,light,light);
            shell(-6,w+3,25,9,f,f-7,n%2 == 0 ? 0x9ab1bf : 0x6c8196);
            strip(-20,25,7,25,f-1,f-5,0x3b4c5e,0x142130);
        }
    }

    private void rotary(float z, int light, boolean gatling) {
        int count = gatling ? 4 : 3;
        for (int i=0;i<count;i++) {
            float x=-27+i*(gatling ? 14 : 18);
            float top = (i==0 || i==count-1) ? 16 : 22;
            shell(x,6,top,3,z,83,0x7e8994);
            strip(x-2,top,x+2,top,z-3,z-11,light,light);
        }
        shell(-6,30,24,9,z-15,z-24,0x8d654b);
        strip(-24,24,13,24,z-17,z-21,0x342a29,DARK);
        for (int n=0;n<3;n++) {
            float x=-24+n*12+kick;
            strip(x,24,x+3,24,z-17,z-21,light,light);
        }
    }

    private void fairing(String type) {
        int primary = switch (type) {
            case "laser_pulse", "phoenix" -> 0xff7232;
            case "fusion", "laser_prism", "warp" -> 0xc084ff;
            case "plasma", "bfg" -> 0x67ffac;
            case "quad_laser", "helix" -> 0x5baaff;
            case "spread" -> 0xffac52;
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
        boolean dual = switch (type) {
            case "vulcan", "gatling", "quad_laser", "helix", "spread" -> true;
            default -> false;
        };
        // Recessed inner brace reaches the bottom sill, under the cut-away side panel.
        if (!upper) {
            strip(25,1,52,-20,84,-36,0x364650,0x16202d);
            strip(52,-20,52,-48,84,-36,0x131f2c,DARK);
            strip(45,-14,47,-16,77,15,0x697b83,0x233947);
        } else {
            strip(-30,-5,34,-5,82,-32,0x253544,DARK);
        }
        switch (type) {
            case "vulcan", "gatling" -> rotary(148-kick,primary,type.equals("gatling"));
            case "laser_prism", "plasma", "omega", "warp" -> split(type,148-kick,primary);
            case "quad_laser", "spread", "helix" -> split(type,137-kick,primary);
            case "fusion", "bfg", "mega_laser" -> coils(149-kick,primary,false);
            case "gauss", "beam_lance" -> coils(155-kick,primary,true);
            case "laser_pulse", "phoenix" -> optical(143-kick,primary,true);
            default -> optical(137-kick,primary,false);
        }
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
        // Slanted service plate and a recessed strip on the outer shoulder.
        strip(-38,22,-28,22,87,25,0x728899,0x253749);
        strip(-38,22,-28,22,58,54,DARK,DARK);
        strip(-37,22,-34,22,80,61,secondary,secondary);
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
        strip(-47,24,19,24,22,18,0x99abb4,0x304152);
        strip(19,24,36,9,22,18,0x96a7b5,0x4c6170);
        strip(-7,24,13,24,15,-22,DARK,0x142431);
        strip(-5,24,-1,24,13,-22,0x536b77,0x293443);
        strip(5,24,9,24,14,-18,primary,primary);
        strip(22,21,32,12,11,-18,0x41566a,0x27333f);
        strip(24,19,29,15,7,-8,secondary,secondary);
        strip(36,2,36,-2,16,-10,secondary,secondary);
    }
}
