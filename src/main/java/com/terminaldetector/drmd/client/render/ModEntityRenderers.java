package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.model.DescentDroneModel;
import com.terminaldetector.drmd.entity.model.PyroShipModel;
import com.terminaldetector.drmd.entity.model.ReactorCoreModel;
import com.terminaldetector.drmd.forge.client.rendering.v1.EntityModelLayerRegistry;
import com.terminaldetector.drmd.forge.client.rendering.v1.EntityRendererRegistry;

public final class ModEntityRenderers {
	private ModEntityRenderers() {}

	public static void register() {
		EntityRendererRegistry.register(ModEntities.BLOCK_BODY, BlockBodyRenderer::new);
		EntityRendererRegistry.register(ModEntities.RAGDOLL, RagdollRenderer::new);
		com.terminaldetector.drmd.client.render.terrain.HybridTerrainModel.register();

		EntityModelLayerRegistry.registerModelLayer(PyroShipRenderer.LAYER, PyroShipModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(PyroShipRenderer.LOW_POLY_LAYER, PyroShipModel::getLowPolyTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(DroneRenderer.LAYER, DescentDroneModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(ReactorDisplayRenderer.LAYER, ReactorCoreModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(TripodRenderer.LAYER,
				com.terminaldetector.drmd.entity.model.TripodModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(SupporterRenderer.LAYER,
				com.terminaldetector.drmd.entity.model.SupporterModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(ScannerRenderer.LAYER,
				com.terminaldetector.drmd.entity.model.ScannerModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(SpiderTurretRenderer.LAYER,
				com.terminaldetector.drmd.entity.model.SpiderTurretModel::getTexturedModelData);
		EntityModelLayerRegistry.registerModelLayer(OblivionSeekerRenderer.LAYER,
				com.terminaldetector.drmd.entity.model.OblivionSeekerModel::getTexturedModelData);

		EntityRendererRegistry.register(ModEntities.PROJECTILE, ProjectileRenderer::new);
		MissileItemModels.register();
		EntityRendererRegistry.register(ModEntities.DRONE, DroneRenderer::new);
        for(var kind:com.terminaldetector.drmd.entity.FlightEnemyKind.values())
            EntityRendererRegistry.register(kind.entityType(),ctx->new FlightEnemyRenderer(ctx,kind));
		EntityRendererRegistry.register(ModEntities.AIR_MINE, AirMineRenderer::new);
		EntityRendererRegistry.register(ModEntities.PYRO_SHIP, PyroShipRenderer::new);
		EntityRendererRegistry.register(ModEntities.REACTOR_DISPLAY, ReactorDisplayRenderer::new);
		EntityRendererRegistry.register(ModEntities.DRONE_SWARM, DroneSwarmRenderer::new);
		EntityRendererRegistry.register(ModEntities.REACTOR_KEEPER, ReactorKeeperRenderer::new);
		EntityRendererRegistry.register(ModEntities.AERIAL_BOMB, AerialBombRenderer::new);
		EntityRendererRegistry.register(ModEntities.END_REACTOR_BOSS, EndReactorBossRenderer::new);
		EntityRendererRegistry.register(ModEntities.SKY_UFO, SkyUfoRenderer::new);
		EntityRendererRegistry.register(ModEntities.TRIPOD, TripodRenderer::new);
        EntityRendererRegistry.register(ModEntities.SHAPES_INFANTRY, ShapesInfantryRenderer::new);
		EntityRendererRegistry.register(ModEntities.SUPPORTER, SupporterRenderer::new);
        EntityRendererRegistry.register(ModEntities.SUBSPACE_FORM, SubspaceFormRenderer::new);
		EntityRendererRegistry.register(ModEntities.SCANNER, ScannerRenderer::new);
		EntityRendererRegistry.register(ModEntities.SPIDER_TURRET, SpiderTurretRenderer::new);
		EntityRendererRegistry.register(ModEntities.OBLIVION_SEEKER, OblivionSeekerRenderer::new);
		EntityRendererRegistry.register(ModEntities.LASER_BARRIER_CART, ctx ->
				new net.minecraft.client.render.entity.MinecartEntityRenderer<>(
						ctx, net.minecraft.client.render.entity.model.EntityModelLayers.MINECART));
	}
}
