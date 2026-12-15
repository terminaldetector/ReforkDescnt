package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.DescentCamera;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.physics.OrientationFrame;
import com.terminaldetector.drmd.entity.model.PyroShipModel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public class PyroShipRenderer extends EntityRenderer<PyroShipEntity> {
	public static final EntityModelLayer LAYER = new EntityModelLayer(Identifier.of(DescentMod.MOD_ID, "pyro_ship"), "main");
	public static final EntityModelLayer LOW_POLY_LAYER = new EntityModelLayer(Identifier.of(DescentMod.MOD_ID, "pyro_ship_low_poly"), "main");
	private static final Identifier TEXTURE = Identifier.of(DescentMod.MOD_ID, "textures/entity/pyro_ship.png");
	private final PyroShipModel<PyroShipEntity> model;
	private final PyroShipModel<PyroShipEntity> lowPolyModel;

	public PyroShipRenderer(EntityRendererFactory.Context ctx) {
		super(ctx);
		this.model = new PyroShipModel<>(ctx.getPart(LAYER));
		this.lowPolyModel = new PyroShipModel<>(ctx.getPart(LOW_POLY_LAYER));
		this.shadowRadius = 0.8f;
	}

    /** Local controls use the live frame. Parked and remote Sol hulls interpolate tracked server quaternions. */
	@Override
	public void render(PyroShipEntity entity, float yaw, float tickDelta, MatrixStack matrices,
					   VertexConsumerProvider consumers, int light) {
		MinecraftClient mc = MinecraftClient.getInstance();

        // Hide only our own cockpit in the primary first-person pass.
		if (mc.player != null && entity.getFirstPassenger() == mc.player
                && DescentCamera.ownsView()
                && !mc.gameRenderer.getCamera().isThirdPerson()) {
			super.render(entity, yaw, tickDelta, matrices, consumers, light);
			return;
		}

		Vec3d forward;
		Vec3d up;
		boolean localPiloted = entity.getFirstPassenger() == mc.player
				&& DescentClientState.enabled && DescentClientState.attitudeValid && ShipAttitudeClient.isPrimed();
		if (localPiloted) {
			var att = ShipAttitudeClient.get();
			forward = att.forward();
			up = att.up();
		} else if (entity.isSolGlider()) {
            var attitude = entity.solOrientation(tickDelta);
            forward = OrientationFrame.toWorld(attitude, new Vec3d(0, 0, 1));
            up = OrientationFrame.toWorld(attitude, new Vec3d(0, 1, 0));
        } else {
			forward = rotationVector(entity.getPitch(), yaw);
			up = new Vec3d(0, 1, 0);
		}
        if (entity.isSolGlider()) {
            boolean distant = entity.squaredDistanceTo(mc.gameRenderer.getCamera().getPos()) > 32 * 32;
            SolPilotRenderer.drawVehicle(matrices, consumers, light, forward, up, distant, entity);
            super.render(entity, yaw, tickDelta, matrices, consumers, light);
            return;
        }
        matrices.push();
        ModelOrientation.applyBasis(matrices, 180f, forward, up);
        matrices.translate(0, -0.5, 0);
        // Both assets bake once. A world-only choice does not alter shared model geometry or physics.
        var selected=com.terminaldetector.drmd.client.config.DescentConfig.ps1Assets.eligible(
                com.terminaldetector.drmd.client.config.DescentConfig.presentationProfile,
                com.terminaldetector.drmd.client.presentation.ScenePresentation.inLowResolutionWorld(),
                com.terminaldetector.drmd.client.portal.OffscreenWorldView.busy())?lowPolyModel:model;
		selected.setAngles(entity, 0, 0, entity.age + tickDelta, 0, 0);
		VertexConsumer vc = consumers.getBuffer(selected.getLayer(TEXTURE));
		selected.render(matrices, vc, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
		matrices.pop();
        // Active construction uses the pilot eye/hull basis, exactly as its physical muzzles.
        if(entity.getFirstPassenger() instanceof net.minecraft.entity.LivingEntity pilot &&
                pilot.getMainHandStack().getItem() instanceof com.terminaldetector.drmd.weapon.items.DescentWeaponItem weapon) {
            Vec3d eye=pilot.getCameraPosVec(tickDelta);
            Vec3d base=entity.getLerpedPos(tickDelta);
            Vec3d right=forward.crossProduct(up).normalize();
            Vec3d orthogonalUp=right.crossProduct(forward).normalize();
            for(var module:com.terminaldetector.drmd.workshop.ConstructionRegistry.getModules(weapon.getDef().id)) {
                if(!com.terminaldetector.drmd.workshop.HybridWeaponModels.contains(module.model)) continue;
                Vec3d anchor=eye.add(forward.multiply(module.posFwd/16f))
                        .add(right.multiply(module.posRgt/16f)).add(orthogonalUp.multiply(module.posUp/16f));
                Vec3d offset=anchor.subtract(base);
                float socketZ=module.model.equals(com.terminaldetector.drmd.workshop.HybridWeaponModels.RAIL)?22:
                        module.model.equals(com.terminaldetector.drmd.workshop.HybridWeaponModels.PLASMA)?19:20;
                var socket=com.terminaldetector.drmd.workshop.HybridWeaponModels.transform(module,
                        new com.terminaldetector.drmd.workshop.HybridWeaponModels.Point(0,-4,socketZ),0,false).div(16);
                Vec3d socketWorld=offset.add(right.multiply(socket.x)).add(orthogonalUp.multiply(socket.y)).subtract(forward.multiply(socket.z));
                Vec3d hullPoint=right.multiply(Math.copySign(.4,module.posRgt)).add(orthogonalUp.multiply(-.5));
                HybridWeaponRenderer.brace(matrices,consumers,hullPoint,socketWorld,light);
                matrices.push(); matrices.translate(offset.x,offset.y,offset.z);
                ModelOrientation.applyBasis(matrices,180f,forward,orthogonalUp);
                HybridWeaponRenderer.draw(matrices,consumers,module,ShotFxRenderer.recoilAt(anchor,tickDelta),WeaponLoadState.get(pilot.getId()),light);
                matrices.pop();
            }
        }
        super.render(entity, yaw, tickDelta, matrices, consumers, light);
    }

	/** Vanilla's own yaw/pitch → look-vector formula, inlined rather than trusted from memory as a
	 * method name/signature on {@code Entity} — see the class-level risk note in this codebase's other
	 * hand-reconstructed API surfaces (aeris-mirai step 6) for why that's the safer bet here. */
	private static Vec3d rotationVector(float pitch, float yaw) {
		double yawRad = Math.toRadians(-yaw - 180.0);
		double pitchRad = Math.toRadians(-pitch);
		double cosPitch = Math.cos(pitchRad);
		return new Vec3d(Math.sin(yawRad) * cosPitch, Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);
	}

	@Override
	public Identifier getTexture(PyroShipEntity entity) {
		return TEXTURE;
	}
}
