package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.presentation.Ps1BodyGeometryLayer;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.model.DescentDroneModel;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public class DroneRenderer extends MobEntityRenderer<DroneEntity, DescentDroneModel<DroneEntity>> {
	public static final EntityModelLayer LAYER = new EntityModelLayer(Identifier.of(DescentMod.MOD_ID, "drone"), "main");
	private static final Identifier TEXTURE = DronePanels.SKIN;
	private final DescentDroneModel<DroneEntity> nativeModel,coarseModel;

	public DroneRenderer(EntityRendererFactory.Context ctx) {
		super(ctx, new DescentDroneModel<>(ctx.getPart(LAYER)), 0.4f);
		nativeModel=model;
		coarseModel=new DescentDroneModel<>(DescentDroneModel.getLowPolyTexturedModelData().createModel());
	}

	@Override
	public void render(DroneEntity entity, float yaw, float tickDelta, MatrixStack matrices,
					   VertexConsumerProvider consumers, int light) {
		matrices.push();
		var previous=model;
		try {
			model=com.terminaldetector.drmd.client.presentation.Ps1WorldAssets.coarse()?coarseModel:nativeModel;
			model.detail(model==nativeModel && com.terminaldetector.drmd.ai.DroneFlightDetail
                    .showSmallHullDetails(dispatcher.getSquaredDistanceToCamera(entity)));
			super.render(entity, yaw, tickDelta, matrices, consumers, light);
		} finally {model=previous;matrices.pop();}
	}

    @Override protected void setupTransforms(DroneEntity drone,MatrixStack stack,float age,float yaw,float delta,float scale){
        // The vanilla renderer already applies the entity scale before setupTransforms.
        stack.translate(0,.45,0);
        super.setupTransforms(drone,stack,age,yaw,delta,scale);
    }
    @Override protected void scale(DroneEntity drone,MatrixStack stack,float delta){
        // Convert vanilla standing coordinates after the common bank/pitch mixin.
        stack.scale(1,-1,-1);
        stack.translate(0,1.501f,0);
    }

    @Override
    protected RenderLayer getRenderLayer(DroneEntity entity, boolean showBody, boolean translucent, boolean outline) {
		return Ps1BodyGeometryLayer.selectMob(super.getRenderLayer(entity, showBody, translucent, outline), TEXTURE);
	}

	@Override
	public Identifier getTexture(DroneEntity entity) {
		return TEXTURE;
	}
}
