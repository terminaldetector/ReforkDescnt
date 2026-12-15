package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.AirMineEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

/** The suspended mine has no limbs, walking pose or ground shadow. */
public class AirMineRenderer extends EntityRenderer<AirMineEntity> {
    private static final Identifier TEXTURE = Identifier.of("drmd", "textures/entity/air_mine.png");
    private static final RenderLayer SOLID = RenderLayer.getEntitySolid(TEXTURE);

    private final MineHull mineHull = new MineHull();

    public AirMineRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
    }

    @Override
    public void render(AirMineEntity mine, float yaw, float delta, MatrixStack matrices,
                       VertexConsumerProvider consumers, int light) {
        boolean hidden = mine.isInvisible();
        if (!hidden || MinecraftClient.getInstance().hasOutline(mine)) {
            var layer = hidden ? RenderLayer.getOutline(TEXTURE) : SOLID;
            boolean held = GravityMobPose.of(mine) != null;
            if (held) {
                matrices.push();
                GravityMobPose.body(mine, matrices, delta, 1);
            }
            mineHull.draw(matrices.peek(), consumers.getBuffer(layer), mine.getId(), mine.age + delta,
                    dispatcher.getSquaredDistanceToCamera(mine), mine.getHeight() * .5f, mine.getWidth() / .54f,
                    mine.hurtTime > 0 ? 0xffff3838 : 0xffffffff, light, LivingEntityRenderer.getOverlay(mine, 0), true);
            if (held) matrices.pop();
        }
        super.render(mine, yaw, delta, matrices, consumers, light);
    }

    @Override public Identifier getTexture(AirMineEntity mine) {
        return TEXTURE;
    }
}
