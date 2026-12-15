package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.client.hud.FlightPalette;
import net.minecraft.client.render.BufferBuilder;

/**
 * Pilot console in eye space. Y is height above the sill, Z points away from the pilot.
 * Draw back to front into one batch so the transparent instruments never write world depth.
 */
final class SolConsoleMesh {
    private final FlightPalette colors = FlightPalette.current();
    private static final int BLACK = 0x070d13;
    private static final int STEPS = 72;
    private static final float[] SIN = new float[STEPS + 1], COS = new float[STEPS + 1];
    static {
        for (int i = 0; i <= STEPS; i++) {
            double a = Math.PI * 2 * i / STEPS;
            SIN[i] = (float)Math.sin(a);
            COS[i] = (float)Math.cos(a);
        }
    }
    private final BufferBuilder buf;
    private final float eye, focal, inset, lip, opacity;

    SolConsoleMesh(BufferBuilder buf, float height, float inset, float lip, float opacity) {
        this.buf = buf;
        eye = height * .5f;
        focal = eye * 1.7320508f;
        this.inset = inset;
        this.lip = lip;
        this.opacity = opacity;
    }

    private void v(float x, float y, float z, int rgb) {
        int alpha = rgb >>> 24;
        buf.vertex(x, y - eye, -focal - z).color(rgb & 0xffffff |
                (int)((alpha == 0 ? 255 : alpha) * opacity + .5f) << 24);
    }

    /** Mirrored quad, measured outwards from the edge of the hotbar. */
    private void face(int side, int rear, int front,
                      float x0, float y0, float z0, float x1, float y1, float z1,
                      float x2, float y2, float z2, float x3, float y3, float z3) {
        v(side * (inset + x0), y0, z0, rear);
        v(side * (inset + x1), y1, z1, rear);
        v(side * (inset + x2), y2, z2, front);
        v(side * (inset + x3), y3, z3, front);
    }

    void housing() {
        // Low recessed tray. The vanilla item slots, XP bar and survival rows keep their positions.
        for (int s = -1; s <= 1; s += 2) {
            face(s, 0x516574, 0x17232e, -inset,lip,0, 4,lip,0, 8,lip-5,-3, -inset,lip-5,-3);
            face(s, 0x192631, BLACK, -inset,lip-5,-3, 9,lip-5,-3, 8,-5,-8, -inset,-5,-8);
            face(s, colors.highlight(), colors.primary(), -inset*.88f,lip,0, -inset*.74f,lip,0,
                    -inset*.74f,lip-1,0, -inset*.88f,lip-1,0);
            // Folded rear cowling, exposed side cheek and metallic chamfers.
            face(s, 0x768798, 0x354354, 1,lip-6,8, 35,36,45, 38,32,40, 2,lip-11,6);
            face(s, 0x798b9c, 0x303f4d, 35,36,45, 128,36,45, 132,32,40, 38,32,40);
            face(s, 0x4d6171, 0x1b2736, 128,36,45, 164,15,24, 158,11,20, 132,32,40);
            face(s, 0x263542, 0x0b131b, 132,32,40, 158,11,20, 164,-9,-6, 112,2,-12);
            face(s, 0x273242, BLACK, 34,33,40, 134,33,40, 119,4,-16, 4,4,-16);
            face(s, 0x384b5b, 0x0e1721, -1,lip-6,7, 36,33,40, 10,4,-16, -2,-4,-4);
            face(s, 0x0a0e14, 0x192836, 6,19,-11, 119,19,-11, 114,-5,-18, -1,-5,-18);
            face(s, 0x536574, 0x293846, 2,15,-10, 114,15,-10, 119,11,-12, 3,11,-12);
            face(s, 0x465565, 0x182633, 114,15,-10, 139,17,1, 154,3,-7, 119,11,-12);
            face(s, 0x2b3c4a, 0x0c1219, 3,11,-12, 119,11,-12, 128,-5,-15, 0,-5,-15);
            for (int i = 0; i < 6; i++) {
                int x = 30 + i * 12;
                face(s, BLACK, 0x233640, x,8,-12, x+9,8,-12, x+7,2,-13, x-2,2,-13);
            }
            face(s, colors.primary(), colors.highlight(), 134,28,36, 145,22,30, 145,20,30, 134,26,36);
            // Recessed optical projector and light trap.
            float cx = s * (inset + 65);
            disc(cx, 21, 54, 33, 0x384b58, BLACK);
            disc(cx, 22, 50, 30, 0x081017, 0x15212a);
            band(cx, 23, 49, 29, 1.6f, 0x566373, STEPS, false);
        }
    }

    void instruments(float thrust, boolean boost, float energy, float shield, float roll, float pitch, boolean radar) {
        float x = inset + 65;
        int shieldColor = shield < .30f ? colors.alert() : colors.secondary();
        gauge(-1, thrust, boost ? colors.highlight() : colors.primary());
        gauge(1, energy, energy < .20f ? colors.alert() : colors.secondary());
        if (radar) {
            disc(-x, 37, 48, 39, FlightPalette.alpha(colors.primary(), 40), FlightPalette.alpha(colors.primary(), 19));
            band(-x, 37, 48, 39, 1.5f, colors.primary(), STEPS, false);
            band(-x, 37, 32, 26, 1, FlightPalette.alpha(colors.primary(), 206), STEPS, false);
            band(-x, 37, 16, 13, 1, FlightPalette.alpha(colors.primary(), 187), STEPS, false);
            for (int i = 0; i < STEPS; i += 3) {
                float r = i % 9 == 0 ? .85f : .94f;
                line(-x + 47*COS[i], 37, 38*SIN[i], -x + r*47*COS[i], 37, r*38*SIN[i], .9f, colors.highlight());
            }
            line(-x-43,37,0, -x+43,37,0, .8f, FlightPalette.alpha(colors.primary(), 153));
            line(-x,37,-36, -x,37,36, .85f, FlightPalette.alpha(colors.primary(), 153));
            for (int s = -1; s <= 1; s += 2) {
                line(-x,37,0, -x+s*24,37,32, 1, FlightPalette.alpha(colors.highlight(), 197));
                line(-x,38,7, -x+s*5,38,-4, 2, colors.text());
            }
        }
        // A split shield arc surrounds the miniature rolling hull.
        disc(x, 33, 46, 31, FlightPalette.alpha(colors.secondary(), 34), FlightPalette.alpha(colors.secondary(), 12));
        band(x, 33, 46, 31, 2.6f, colors.track(), STEPS, true);
        band(x, 33, 46, 31, 2.6f, shieldColor, Math.round(STEPS * shield), true);
        band(x, 33, 40, 26, .8f, FlightPalette.alpha(colors.secondary(), 160), STEPS, false);
        hull(x, roll, pitch);
    }

    private void gauge(int side, float ratio, int color) {
        for (int i = 0; i < 10; i++) {
            float y = 10 + i * 3.1f, x = 118 + i, z = 2 + i * 2.6f;
            int tint = i < Math.round(10 * ratio) ? color : 0x354653;
            face(side, tint, tint, x,y,z, x+12,y-4,z, x+12,y-2,z, x,y+2,z);
        }
        face(side, color, color, 14,13,-10, 28,13,-10, 28,11,-10, 14,11,-10);
    }

    private void hull(float x, float roll, float pitch) {
        float a = (float)Math.toRadians(-roll);
        float cos = (float)Math.cos(a), sin = (float)Math.sin(a);
        float y = 48, nose = y - Math.clamp(pitch * .1f, -9, 9);
        for (int side = -1; side <= 1; side += 2) {
            float wx = x + side * 29 * cos, wy = y + side * 29 * sin;
            float ex = x + side * 12 * cos, ey = y + side * 12 * sin;
            v(x,nose,21,FlightPalette.alpha(colors.highlight(), 204)); v(wx,wy,-8,FlightPalette.alpha(colors.primary(), 136));
            v(ex,ey,-11,FlightPalette.alpha(colors.primary(), 41)); v(x,y,-15,FlightPalette.alpha(colors.primary(), 72));
            line(x,nose,21, wx,wy,-8, 1.5f, colors.highlight());
            line(wx,wy,-8, ex,ey,-11, 1.4f, colors.primary());
            line(ex,ey,-11, x,nose,21, 1.3f, colors.primary());
            line(ex,ey,-11, x,y,-15, 1.2f, colors.highlight());
            line(ex-2,ey,-12, ex+2,ey,-12, 3.2f, colors.secondary());
        }
        line(x,y,-15, x,nose,21, 1.2f, colors.highlight());
    }

    /** Elevation stems distinguish contacts above/below the glider through a complete roll. */
    void contact(float right, float up, float forward, boolean hostile) {
        float x = -(inset + 65) + 44 * right, z = forward * 35, y = 37 + up * 26;
        int color = hostile ? colors.alert() : colors.secondary();
        line(x,37,z, x,y,z, .95f, color);
        line(x-1.8f,y,z, x+1.8f,y,z, hostile ? 4 : 2.6f, color);
    }

    private void disc(float x, float y, float rx, float rz, int edge, int centre) {
        for (int i = 0; i < STEPS; i += 2) {
            v(x,y,0,centre);
            for (int j = i; j <= i+2; j++) v(x+rx*COS[j],y,rz*SIN[j],edge);
        }
    }

    private void band(float x, float y, float rx, float rz, float w, int color, int end, boolean split) {
        for (int i = 0; i < end && i < STEPS; i++) {
            if (split && i % 18 == 0) continue;
            v(x+rx*COS[i],y,rz*SIN[i],color);
            v(x+rx*COS[i+1],y,rz*SIN[i+1],color);
            v(x+(rx-w)*COS[i+1],y,(rz-w)*SIN[i+1],color);
            v(x+(rx-w)*COS[i],y,(rz-w)*SIN[i],color);
        }
    }

    /** A camera-facing ribbon of constant apparent thickness, including along the depth axis. */
    private void line(float x, float y, float z, float u, float v, float w, float width, int color) {
        float k = (focal + z) / (focal + w);
        float dx = u*k - x, dy = (v-eye)*k - (y-eye);
        float length = (float)Math.sqrt(dx*dx + dy*dy);
        if (length < .001f) return;
        float ax = -.5f * width * dy / length, ay = .5f * width * dx / length;
        v(x+ax,y+ay,z,color); v(x-ax,y-ay,z,color);
        v(u-ax,v-ay,w,color); v(u+ax,v+ay,w,color);
    }
}
