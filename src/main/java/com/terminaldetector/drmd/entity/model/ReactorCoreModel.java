package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.DescentMod;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import java.util.EnumSet;

/** The assembly is centred on the plasma. Model coordinates are in sixteenths, Y up.
 * The stationary plant uses the same split flywheels around real, editable blocks. */
public final class ReactorCoreModel {
    public static final Identifier TEXTURE = Identifier.of(DescentMod.MOD_ID, "textures/entity/reactor_dynamo.png");
    public static final int CYAN = 0xff68faff, VIOLET = 0xffe584ff, ALARM = 0xffff473a;
    private static final int LIT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final int WHITE = 0xffffffff;
    private static final RotationAxis X = RotationAxis.POSITIVE_X, Y = RotationAxis.POSITIVE_Y, Z = RotationAxis.POSITIVE_Z;

    private ReactorCoreModel() {}

    // UV rectangles live in scripts/art/reactor.py. Only one copy of each sector is baked.
    private static final ModelPart.Cuboid
            PLASMA = part(0,0, 0,0,0, 12,12,12),
            AXIS = part(48,0, 0,0,0, 3,24,3),
            INSULATOR = part(64,0, 0,12,0, 8,2,8),
            MAGNET = part(0,32, 0,17,0, 15,4,15),
            WINDING = part(0,52, 0,14,0, 11,2,11),
            SHOE = part(64,12, 0,20,0, 7,3,8),
            GUARD = part(96,0, 0,13,12, 6,8,5),
            RIB = part(96,14, 0,11,13, 4,10,4),
            STRIPE = part(112,14, 0,11,15, 2,7,1),
            ARM = part(64,32, 0,16.5f,8, 4,3,10),
            LINK = part(64,48, 0,0,20, 7,2,2),
            FILAMENT = part(86,48, 0,0,21.375f, 6,1,1),
            COUPLER = part(64,55, 0,0,20, 6,5,4),
            PORT = part(85,55, 0,0,23.625f, 4,2,1),
            CLIP = part(96,55, 0,0,21.25f, 5,3,4),
            BEARING = part(0,68, 0,21.5f,0, 6,3,6);

    private static ModelPart.Cuboid part(int u, int v, float x, float y, float z, int w, int h, int d) {
        return new ModelPart.Cuboid(u,v,x-w*.5f,y-h*.5f,z-d*.5f,w,h,d,0,0,0,false,128,128,EnumSet.allOf(Direction.class));
    }

    private static void draw(ModelPart.Cuboid part, MatrixStack m, VertexConsumer out, int light, int tint) {
        part.renderCuboid(m.peek(), out, light, OverlayTexture.DEFAULT_UV, tint);
    }

    public static void render(MatrixStack m, VertexConsumer out, int light, float time, int colour, float health) {
        boolean critical = health < .35f;
        if (critical) colour = ALARM;
        float beat = MathHelper.sin(time * (critical ? .34f : .13f));
        draw(AXIS,m,out,LIT,colour);
        m.push();
        m.multiply(Y.rotation(time*.046f));
        // Align the body diagonal with the two injector tips.
        m.multiply(Z.rotation(.6154797f));
        m.multiply(X.rotation(-.7853982f));
        float expansion = .91f + beat * (critical ? .09f : .045f);
        m.scale(expansion,expansion,expansion);
        draw(PLASMA,m,out,LIT,colour);
        m.pop();

        for (int pole=0; pole<2; pole++) {
            m.push();
            if (pole==1) m.multiply(X.rotationDegrees(180));
            m.multiply(Y.rotationDegrees(22.5f + 45*pole));
            draw(MAGNET,m,out,light,WHITE);
            draw(WINDING,m,out,light,WHITE);
            draw(INSULATOR,m,out,LIT,colour);
            draw(SHOE,m,out,light,WHITE);
            draw(BEARING,m,out,light,WHITE);
            for (int i=0; i<4; i++) {
                m.multiply(Y.rotationDegrees(90));
                draw(ARM,m,out,light,WHITE);
                // Opposite guards fall away at the two damage thresholds.
                boolean exposed = i==0 && health < (pole==0 ? .7f : .35f);
                if (!exposed) draw(GUARD,m,out,light,WHITE);
                draw(RIB,m,out,light,exposed ? 0xffa57860 : WHITE);
                draw(STRIPE,m,out,LIT,exposed ? ALARM : colour);
            }
            m.pop();
        }
        rings(m,out,light,time,colour,critical);
    }

    /** Equal and opposite rotation, with a slight wobble on the damaged bearings. */
    public static void rings(MatrixStack m, VertexConsumer out, int light, float time, int colour, boolean critical) {
        // A Minecraft day contains exactly 100 revolutions and 20 precession cycles.
        float spin = time * (float)(Math.TAU / 240);
        for (int side=-1; side<=1; side+=2) {
            m.push();
            m.translate(0, side*5.5/16, 0);
            m.multiply(Y.rotation(spin*.2f));
            m.multiply(X.rotation(side*(.085f + (critical ? .04f*MathHelper.sin(time * (float)(Math.TAU / 20)) : 0))));
            m.multiply(Y.rotation(side*spin));
            for (int i=0; i<16; i++) {
                if (i%4==0) {
                    draw(COUPLER,m,out,light,WHITE);
                    draw(CLIP,m,out,light,WHITE);
                    draw(PORT,m,out,LIT,colour);
                } else {
                    draw(LINK,m,out,light,WHITE);
                    draw(FILAMENT,m,out,LIT,i%4==2 ? WHITE : colour);
                }
                m.multiply(Y.rotationDegrees(22.5f));
            }
            m.pop();
        }
    }
}
