package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.ReactorDisplayEntity;
import com.terminaldetector.drmd.entity.model.ReactorCoreModel;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public final class ReactorDisplayRenderer extends EntityRenderer<ReactorDisplayEntity> {
    public ReactorDisplayRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
    }

    @Override
    public void render(ReactorDisplayEntity entity, float yaw, float delta, MatrixStack matrices,
                       VertexConsumerProvider consumers, int light) {
        matrices.push();
        matrices.translate(0, 1.5, 0);
        var out = consumers.getBuffer(RenderLayer.getEntitySolid(ReactorCoreModel.TEXTURE));
        ReactorCoreModel.render(matrices, out, light, entity.age + delta, ReactorCoreModel.CYAN, 1);
        matrices.pop();
        super.render(entity, yaw, delta, matrices, consumers, light);
    }

    @Override public Identifier getTexture(ReactorDisplayEntity entity) {
        return ReactorCoreModel.TEXTURE;
    }
}
