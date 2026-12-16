package com.terminaldetector.drmd.client.render;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/** Rigid attachments measured in vanilla model pixels. Only the optics and ports are emissive. */
public final class PrimeArmour {
    public interface DragonPose {
        MatrixStack.Entry drmd$visor();
        MatrixStack.Entry drmd$harness();
    }

    private static final RenderLayer LAYER = RenderLayer.getEntitySolid(Identifier.ofVanilla("textures/misc/white.png"));
    private static final int FRAME = 0x202135, STEEL = 0x747995, EDGE = 0xb8bfd4, VOID = 0x080917;
    private static final int VIOLET = 0xc240ff, HOT = 0xff4828, AMBER = 0xffac38;
    private static final List<Plate> HEAD = new ArrayList<>(), BACK = new ArrayList<>(), WITHER = new ArrayList<>();
    private record Plate(ModelPart.Cuboid shape, int colour, boolean lit) {}

    private PrimeArmour() {}

    static {
        // Forehead shell, split brow, armoured muzzle and luminous rangefinder.
        plate(HEAD, FRAME, 0,-6,-4, 18,6,15);
        plate(HEAD, STEEL, 0,-8,-5, 13,3,15);
        plate(HEAD, FRAME, 0,-2,-12, 17,5,3);
        plate(HEAD, VOID, 0,-2,-13.6f, 15,3,1);
        plate(HEAD, VIOLET, 0,-2,-14.2f, 12,1,0.6f);
        plate(HEAD, HOT, 0,-2,-14.6f, 2,2,0.6f);
        plate(HEAD, STEEL, 0,-1,-19, 13,2,5);
        plate(HEAD, FRAME, 0,1,-23, 13,5,3);
        plate(WITHER, FRAME, 0,6,1, 25,4,5);
        plate(WITHER, STEEL, 0,7,-2, 6,6,2);
        plate(WITHER, VOID, 0,7,-3.2f, 4,4,1);
        plate(WITHER, HOT, 0,7,-3.9f, 2,2,0.7f);
        for (int side : new int[]{-1,1}) {
            plate(HEAD, STEEL, side*8.5f,0,-3, 3,11,12);
            plate(HEAD, VIOLET, side*10.1f,-2,-4, .5f,2,8);
            plate(HEAD, EDGE, side*6,-5,-12, 5,2,4);
            plate(HEAD, STEEL, side*8,-10,3, 3,7,5);
            plate(HEAD, VIOLET, side*8,-14,4, 1.5f,2,3);
            plate(HEAD, EDGE, side*5,4,-23, 1.5f,5,2);
            // Saddle, segmented spine rails, side modules below the wing roots.
            plate(BACK, FRAME, side*9,0,10, 8,5,49);
            for(int i=0;i<4;i++) {
                plate(BACK, STEEL, side*9,-3, -9+i*12, 7,2,9);
                plate(BACK, VIOLET, side*9,-4.2f, -9+i*12, 3,.6f,6);
            }
            plate(BACK, STEEL, side*13,7,-3, 6,14,11);
            pod(BACK, side*18, 10, -9, 1.7f, VIOLET);
            pod(WITHER, side*11, 7, 0, 1, HOT);
        }
    }

    private static void pod(List<Plate> parts, float x, float y, float z, float s, int accent) {
        plate(parts, FRAME,x,y,z, 8*s,7*s,12*s);
        plate(parts, STEEL,x,y-3.5f*s,z, 7*s,s,10*s);
        plate(parts, EDGE,x,y,z-6*s, 8.5f*s,7.5f*s,1.5f*s);
        plate(parts, VOID,x,y,z-7*s, 7.5f*s,6.5f*s,s);
        plate(parts, STEEL,x,y,z+6*s, 7*s,6*s,2*s);
        plate(parts, accent,x,y,z+7.2f*s, 5*s,2*s,.6f*s);
        for(int side : new int[]{-1,1}) {
            plate(parts, accent,x+side*4*s,y,z, .5f*s,s,8*s);
            for(int row : new int[]{-1,1}) {
                float cx=x+side*1.85f*s, cy=y+row*1.55f*s;
                plate(parts, STEEL,cx,cy,z-7.7f*s, 2.7f*s,2.6f*s,1.4f*s);
                plate(parts, VOID,cx,cy,z-8.5f*s, 2*s,2*s,.6f*s);
                plate(parts, row<0 ? accent : AMBER,cx,cy,z-8.9f*s, 1.2f*s,1.2f*s,.6f*s);
            }
        }
    }

    private static void plate(List<Plate> parts, int rgb, float x, float y, float z, float w, float h, float d) {
        var shape = new ModelPart.Cuboid(0,0, x-w/2,y-h/2,z-d/2,w,h,d,0,0,0,false,256,256, EnumSet.allOf(Direction.class));
        parts.add(new Plate(shape, 0xff000000 | rgb, rgb==HOT || rgb==AMBER || rgb==VIOLET));
    }

    public static void wither(WitherEntity boss, MatrixStack.Entry pose, VertexConsumerProvider provider, int light) {
        var name = boss.getCustomName();
        if (!boss.isInvisible() && name != null && name.getContent() instanceof TranslatableTextContent key
                && key.getKey().equals("entity.drmd.prime_wither")) draw(WITHER, pose, provider, light);
    }

    public static void dragon(DragonPose pose, VertexConsumerProvider provider, int light) {
        draw(HEAD, pose.drmd$visor(), provider, light);
        draw(BACK, pose.drmd$harness(), provider, light);
    }

    /** Use the same fitted plates on a private book model without borrowing a boss or dispatcher. */
    public static void preview(MatrixStack matrices, VertexConsumer out, ModelPart root, boolean dragon) {
        VertexConsumerProvider plates = layer -> out;
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        if (!dragon) {
            draw(WITHER, matrices.peek(), plates, light);
            return;
        }
        matrices.push();
        root.getChild("head").rotate(matrices);
        draw(HEAD, matrices.peek(), plates, light);
        matrices.pop();
        matrices.push();
        root.getChild("body").rotate(matrices);
        draw(BACK, matrices.peek(), plates, light);
        matrices.pop();
    }

    private static void draw(List<Plate> plates, MatrixStack.Entry pose, VertexConsumerProvider provider, int light) {
        if (pose == null) return;
        var vertices = provider.getBuffer(LAYER);
        for (var p : plates) p.shape.renderCuboid(pose, vertices,
                p.lit ? LightmapTextureManager.MAX_LIGHT_COORDINATE : light, OverlayTexture.DEFAULT_UV, p.colour);
    }
}
