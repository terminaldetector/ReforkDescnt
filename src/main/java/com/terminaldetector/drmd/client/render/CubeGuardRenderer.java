package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.mob.CubeGuardCycle.Face;
import com.terminaldetector.drmd.entity.mob.CubeGuardEntity;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;

import java.util.EnumSet;

/** Each shutter slides on its own face. The visible target comes from the server's aperture state. */
public final class CubeGuardRenderer extends EntityRenderer<CubeGuardEntity> {
    public static final Identifier SKIN = Identifier.ofVanilla("textures/misc/white.png");
    private static final int LIT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final Face[] SIDES = {Face.NORTH, Face.EAST, Face.WEST, Face.SOUTH, Face.UP, Face.DOWN};
    private static final ModelPart.Cuboid CORE = part(0, 0, 0, 22, 22, 22),
            PLATE = part(0, 0, 11.22f, 20, 20, .4f),
            DOOR = part(0, 0, 11.65f, 6, 14, .4f),
            EYE = part(0, 0, 11.48f, 7, 7, .1f),
            STRIP = part(0, 8, 11.55f, 10, 1, .2f);

    public CubeGuardRenderer(EntityRendererFactory.Context context) { super(context); }

    private static ModelPart.Cuboid part(float x,float y,float z,float w,float h,float d) {
        return new ModelPart.Cuboid(0,0,x-w/2,y-h/2,z-d/2,w,h,d,0,0,0,false,128,128,EnumSet.allOf(Direction.class));
    }

    @Override public Identifier getTexture(CubeGuardEntity entity) { return SKIN; }

    @Override public void render(CubeGuardEntity guard, float yaw, float delta, MatrixStack m, VertexConsumerProvider out, int light) {
        if (!guard.isInvisible()) {
            m.push();
            GravityMobPose.body(guard, m, delta, 1);
            m.translate(0, guard.getHeight() * .5, 0);
            draw(m, out.getBuffer(RenderLayer.getEntitySolid(SKIN)), light, guard.aperture(), guard.opening(delta));
            m.pop();
        }
        super.render(guard, yaw, delta, m, out, light);
    }

    public static void draw(MatrixStack m, VertexConsumer buf, int light, Face active, float aperture) {
        int uv = OverlayTexture.DEFAULT_UV;
        CORE.renderCuboid(m.peek(), buf, light, uv, 0xff15283c);
        for (var face : SIDES) {
            m.push();
            switch (face) {
                case EAST -> m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(90));
                case WEST -> m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-90));
                case UP -> m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90));
                case DOWN -> m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90));
                case NORTH -> m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180));
            }
            boolean open = face == active;
            PLATE.renderCuboid(m.peek(), buf, light, uv, 0xff334f61);
            EYE.renderCuboid(m.peek(), buf, LIT, uv, open ? 0xfffee8a6 : 0xff0d2535);
            for (int i = 0; i < 2; ++i) {
                m.push();
                if (i == 1) m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(180));
                STRIP.renderCuboid(m.peek(), buf, LIT, uv, open ? 0xffff963d : 0xff45ded5);
                m.translate((3 + (open ? 3.75f * aperture : 0)) / 16, 0, 0);
                DOOR.renderCuboid(m.peek(), buf, light, uv, 0xffc3d3db);
                m.pop();
            }
            m.pop();
        }
    }
}
