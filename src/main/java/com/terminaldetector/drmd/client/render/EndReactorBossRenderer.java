package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.model.ReactorCoreModel;
import com.terminaldetector.drmd.world.end.EndReactorBossEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public final class EndReactorBossRenderer extends EntityRenderer<EndReactorBossEntity> {
    public static final Identifier TEXTURE = ReactorCoreModel.TEXTURE;
    private static final float SCALE = 3.5f * 16 / 46;

    public EndReactorBossRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
        this.shadowRadius = 1.65f;
    }

    @Override
    public void render(EndReactorBossEntity entity, float yaw, float delta, MatrixStack matrices,
                       VertexConsumerProvider consumers, int light) {
        matrices.push();
        matrices.translate(0, entity.getHeight()*.5, 0);
        matrices.scale(SCALE,SCALE,SCALE);
        var out = consumers.getBuffer(RenderLayer.getEntitySolid(TEXTURE));
        ReactorCoreModel.render(matrices, out, light, entity.age + delta, ReactorCoreModel.VIOLET,
                entity.getHealth()/entity.getMaxHealth());
        matrices.pop();
        super.render(entity, yaw, delta, matrices, consumers, light);
    }

    public static void drawPreview(MatrixStack matrices, VertexConsumer out, int light) {
        matrices.push();
        matrices.scale(SCALE,SCALE,SCALE);
        ReactorCoreModel.render(matrices, out, light, 16, ReactorCoreModel.VIOLET, 1);
        matrices.pop();
    }

    @Override public Identifier getTexture(EndReactorBossEntity entity) {
        return TEXTURE;
    }
}
