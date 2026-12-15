package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.render.GravityMobPose;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.gravity.FootGravityCamera;
import com.terminaldetector.drmd.client.render.ModelOrientation;
import com.terminaldetector.drmd.client.render.CyberGolemRenderer;
import net.minecraft.client.render.entity.model.IronGolemEntityModel;
import net.minecraft.entity.passive.IronGolemEntity;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import com.terminaldetector.drmd.world.gravity.ActorPhysicsProfile;
import com.terminaldetector.drmd.ai.FlightAttitude;
import com.terminaldetector.drmd.client.render.SolPilotRenderer;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Use the physical hull or wearable Sol in world views and orient remaining living models normally. */
@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererMixin {

    @Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/model/EntityModel;setAngles(Lnet/minecraft/entity/Entity;FFFFF)V", shift = At.Shift.AFTER))
    private void drmd$poseBiped(LivingEntity entity, float yaw, float delta, MatrixStack matrices,
                                VertexConsumerProvider buffers, int light, CallbackInfo ci) {
        var pose = GravityMobPose.of(entity);
        if (pose != null && ((LivingEntityRenderer<?,?>)(Object)this).getModel() instanceof BipedEntityModel<?> biped)
            pose.biped(biped, entity.age + delta, delta, false);
    }

    @Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("RETURN"))
    private void drmd$restoreBiped(LivingEntity entity, float yaw, float delta, MatrixStack matrices,
                                    VertexConsumerProvider buffers, int light, CallbackInfo ci) {
        var pose = GravityMobPose.of(entity);
        if (pose != null && ((LivingEntityRenderer<?,?>)(Object)this).getModel() instanceof BipedEntityModel<?> biped)
            pose.biped(biped, entity.age + delta, delta, true);
    }

	@Inject(method = "setupTransforms(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/util/math/MatrixStack;FFFF)V",
			at = @At("RETURN"))
	private void drmd$alignLocalUp(LivingEntity entity, MatrixStack matrices,
								   float animationProgress, float bodyYaw, float tickDelta, float scale,
								   CallbackInfo ci) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if(ActorPhysicsProfile.bankedModel(entity)) {
			Vec3d forward=entity.getRotationVec(tickDelta);
			float bank=entity instanceof com.terminaldetector.drmd.entity.DroneEntity drone
                ?drone.displayedFlightRoll(tickDelta):ActorPhysicsProfile.roll(entity);
            ModelOrientation.applyBasis(matrices,bodyYaw,forward,FlightAttitude.upOf(forward,bank));
			return;
		}
		if(ActorFrames.active(entity)) {
			Vec3d up=ActorFrames.up(entity);
			ModelOrientation.applyBasis(matrices,bodyYaw,ActorFrameMath.toWorld(Vec3d.fromPolar(0,bodyYaw),up),up);
            GravityMobPose.body(entity, matrices, tickDelta, scale);
			return;
		}
        GravityMobPose.body(entity, matrices, tickDelta, scale);
        if(entity instanceof net.minecraft.entity.player.PlayerEntity player&&com.terminaldetector.drmd.world.contraption.boarding.BoardingPose.active(player)) {
            var local=com.terminaldetector.drmd.world.contraption.boarding.PassengerFrame.up(com.terminaldetector.drmd.world.contraption.boarding.BoardingPose.renderFrame(player,tickDelta));
            Vec3d up=new Vec3d(local.x(),local.y(),local.z()),look=com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.mc(com.terminaldetector.drmd.world.contraption.boarding.BoardingPose.renderLook(player,tickDelta));
            Vec3d forward=look.subtract(up.multiply(look.dotProduct(up)));
            if(forward.lengthSquared()>1e-8)ModelOrientation.applyBasis(matrices,bodyYaw,forward.normalize(),up);
            return;
        }
		// Only the local pilot: nobody else's attitude is synced to this client, so a remote player
		// has nothing to orient by and is left to vanilla.
		if (mc.player != entity) return;

		if (DescentClientState.enabled) {
			if (!DescentClientState.attitudeValid || !ShipAttitudeClient.isPrimed()) return;
			var att = ShipAttitudeClient.get();
			ModelOrientation.applyBasis(matrices, bodyYaw, att.forward(), att.up());
			return;
		}

		// Foot gravity follows the smoothed up vector rather than the raw synced one, so the model
		// rolls onto the wall over the same 0.4 s the view does instead of snapping ahead of it.
		if (FootGravityCamera.settled()) return;
		Vec3d up = FootGravityCamera.visualUp();
		Vec3d look = entity.getRotationVec(tickDelta);
		Vec3d forward = look.subtract(up.multiply(look.dotProduct(up)));
		if (forward.lengthSquared() < 1e-6) return;
		ModelOrientation.applyBasis(matrices, bodyYaw, forward, up);
	}

	/** Cancel only if a real hull or a drawn wearable Sol replaces this player. */
	@Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
			at = @At("HEAD"), cancellable = true)
	private void drmd$hidePilotInShip(LivingEntity entity, float yaw, float tickDelta, MatrixStack matrices,
									  VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
		if (entity instanceof PlayerEntity pilot
                && SolPilotRenderer.replacePilot(pilot, tickDelta, matrices, vertexConsumers, light)) {
			ci.cancel();
		}
	}

	@Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;pop()V", ordinal = 0))
	private void drmd$primePods(LivingEntity entity, float yaw, float delta, MatrixStack matrices,
								VertexConsumerProvider buffers, int light, CallbackInfo ci) {
		if (entity instanceof IronGolemEntity golem
                && ((LivingEntityRenderer<?,?>)(Object)this).getModel() instanceof IronGolemEntityModel<?> rig)
            CyberGolemRenderer.draw(golem,rig,delta,matrices,buffers,light);
        if (entity instanceof net.minecraft.entity.boss.WitherEntity wither)
			com.terminaldetector.drmd.client.render.PrimeArmour.wither(wither, matrices.peek(), buffers, light);
	}
}
