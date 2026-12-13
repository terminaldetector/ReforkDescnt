package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.mob.ScannerEntity;
import com.terminaldetector.drmd.entity.model.ScannerModel;
import com.terminaldetector.drmd.ai.DroneFlightDetail;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;


public class ScannerRenderer extends MobEntityRenderer<ScannerEntity, ScannerModel> {
	public static final EntityModelLayer LAYER =
			new EntityModelLayer(Identifier.of(DescentMod.MOD_ID, "scanner"), "main");
	private static final Identifier TEXTURE =
			Identifier.of(DescentMod.MOD_ID, "textures/entity/scanner.png");

	public ScannerRenderer(EntityRendererFactory.Context ctx) {
		super(ctx, new ScannerModel(ctx.getPart(LAYER)), 0.35f);
	}

    @Override protected void setupTransforms(ScannerEntity entity,MatrixStack matrices,float age,float yaw,float delta,float scale) {
        // Rotate about the centre. The shared LivingEntityRenderer mixin already applies
        // the pitch and bank in FlightHullPose basis. Do not apply a second roll here.
        matrices.translate(0,.5,0);
        super.setupTransforms(entity,matrices,age,yaw,delta,scale);
    }

    @Override protected void scale(ScannerEntity entity,MatrixStack matrices,float delta) {
        // Convert vanilla model -Z nose and -Y top and cancel its standing origin.
        matrices.scale(1,-1,-1);
        matrices.translate(0,1.501f,0);
        model.detail(DroneFlightDetail.showSmallHullDetails(dispatcher.getSquaredDistanceToCamera(entity)));
    }

	@Override
	public Identifier getTexture(ScannerEntity entity) {
		return TEXTURE;
	}
}
