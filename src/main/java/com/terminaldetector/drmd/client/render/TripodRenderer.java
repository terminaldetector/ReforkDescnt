package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.entity.model.TripodModel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public class TripodRenderer extends MobEntityRenderer<TripodEntity, TripodModel> {
	public static final EntityModelLayer LAYER =
			new EntityModelLayer(Identifier.of(DescentMod.MOD_ID, "tripod"), "main");
	private static final Identifier TEXTURE =
			Identifier.of(DescentMod.MOD_ID, "textures/entity/tripod.png");

	public TripodRenderer(EntityRendererFactory.Context ctx) {
		super(ctx, new TripodModel(ctx.getPart(LAYER)), 1.85f);
	}

	@Override
	protected void scale(TripodEntity entity, MatrixStack matrices, float tickDelta) {
		// Vanilla applies the SCALE attribute upstream. All our pivots are measured in
		// hundredths of deployed height, including the origin of the local ground plane.
		float scale=(float)entity.tripodClass().height()/6.25f;
		float width=scale*(entity.isStowed()?.64f:1);
		matrices.scale(width,scale*(entity.isStowed()?.55f:1),width);
		shadowRadius=entity.getWidth()*.32f;
		double distance=MinecraftClient.getInstance().gameRenderer.getCamera().getPos().squaredDistanceTo(entity.getPos());
		double near=entity.getHeight()*10;
		model.setDistant(distance>near*near);
	}

	@Override
	public Identifier getTexture(TripodEntity entity) {
		return TEXTURE;
	}
}
