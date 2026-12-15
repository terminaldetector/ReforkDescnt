package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.physics.GravityMobMotion;
import com.terminaldetector.drmd.world.gravity.ActorPhysicsProfile;
import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.world.portal.MobPortalPose;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.terminaldetector.drmd.physics.GravityMobMotion.Phase.*;

/** Transient display state on the actual client mob. Step once per tick, even when drawn
 * in several portal views. Vanilla still owns hitboxes, part pivots, fuse and death. */
public final class GravityMobPose {
    public interface Access { GravityMobPose drmd$gravityPose(); }

    private final Quaternionf before = new Quaternionf(), rotation = new Quaternionf();
    private final float side, seed;
    private final float[] saved = new float[6 * 3];
    private float previousWeight, weight, previousSwing, swing, springSpeed;
    private float previousFlight, flight;
    private boolean restoring;

    private GravityMobPose(MobEntity mob) {
        int hash = mob.getUuid().hashCode();
        side = (hash & 1) == 0 ? 1 : -1;
        seed = (hash & 255) * .02454f;
    }

    public static GravityMobPose of(Entity entity) {
        return entity instanceof Access access ? access.drmd$gravityPose() : null;
    }

    public static GravityMobPose step(MobEntity mob, GravityMobPose pose) {
        var phase = GravityMobMotion.phase(mob);
        if (phase == FREE && pose == null) return null;
        if (ActorPhysicsProfile.bankedModel(mob) || !mob.isAlive()) return null;
        if (pose == null) pose = new GravityMobPose(mob);
        pose.advance(mob, phase);
        return phase == FREE && pose.previousWeight == 0 ? null : pose;
    }

    private void advance(MobEntity mob, GravityMobMotion.Phase phase) {
        before.set(rotation);
        previousWeight = weight;
        previousFlight = flight;
        previousSwing = swing;
        weight = Math.clamp(weight + (phase == FREE ? -.125f : .22f), 0f, 1f);
        flight = Math.clamp(flight + (phase == THROWN ? .3f : -.18f), 0f, 1f);

        // A damped pendulum lags behind the gripped torso. Local acceleration reverses
        // when the pilot sweeps back, including on a wall or ceiling.
        var v = mob.getVelocity();
        var local = basis(mob.bodyYaw, ActorFrames.up(mob)).conjugate()
                .transform(new Vector3f((float)v.x, (float)v.y, (float)v.z));
        float drive = Math.clamp(local.z, -1f, 1f);
        springSpeed = .76f * springSpeed + .18f * (drive - swing);
        swing = Math.clamp(swing + springSpeed, -1.2f, 1.2f);
        float t = mob.age * .24f + seed;
        if (phase == THROWN) {
            float speed = Math.min(1.8f, local.length());
            rotation.rotateXYZ(side * (.12f + speed * .15f), .035f, .09f + speed * .055f).normalize();
        } else if (phase == HELD) {
            float pitch = -.47f + swing * .63f + .08f * MathHelper.sin(t);
            float roll = side * .28f + .72f * Math.clamp(local.x, -1f, 1f) + .12f * MathHelper.cos(t * .81f);
            rotation.slerp(new Quaternionf().rotationXYZ(pitch, side * .15f, roll), .27f);
        } else {
            rotation.slerp(new Quaternionf(), previousWeight > 0 ? 1 - weight / previousWeight : 1);
        }
    }

    public static void body(Entity entity, MatrixStack matrices, float delta, float scale) {
        var pose = of(entity);
        if (pose == null || scale <= 0) return;
        float centre = .5f * entity.getHeight() / scale;
        matrices.translate(0, centre, 0);
        matrices.multiply(new Quaternionf(pose.before).slerp(pose.rotation, delta));
        matrices.translate(0, -centre, 0);
    }

    /** Only angles recomputed by vanilla at the start of every setAngles call are touched.
     * This also poses the separate charged creeper shell without leaking to the next mob. */
    public void fourLegs(float delta, float age, ModelPart head, ModelPart leftFront, ModelPart rightFront,
                         ModelPart leftHind, ModelPart rightHind) {
        float w = MathHelper.lerp(delta, previousWeight, weight);
        float loose = MathHelper.lerp(delta, previousFlight, flight);
        float lag = MathHelper.lerp(delta, previousSwing, swing);
        float beat = MathHelper.sin(seed + age * .46f) * (.14f + loose * .35f);
        head.pitch = MathHelper.lerp(w, head.pitch, .47f + lag * .28f - beat * .42f);
        head.yaw = MathHelper.lerp(w, head.yaw, side * .19f + beat * .31f);
        float trail = lag * .65f;
        leftFront.pitch = MathHelper.lerp(w, leftFront.pitch, trail - .31f + beat);
        rightFront.pitch = MathHelper.lerp(w, rightFront.pitch, trail - .51f - beat * .72f);
        leftHind.pitch = MathHelper.lerp(w, leftHind.pitch, trail + .48f - beat);
        rightHind.pitch = MathHelper.lerp(w, rightHind.pitch, trail + .29f + beat * .83f);
    }

    /** Called after the most specific vanilla model (including zombies) finishes its pose.
     * Armour features copy these angles. Restore the shared model after its final layer. */
    public void biped(BipedEntityModel<?> model, float age, float delta, boolean restore) {
        if (restore && !restoring) return;
        restoring = !restore;
        float w = MathHelper.lerp(delta, previousWeight, weight);
        float loose = MathHelper.lerp(delta, previousFlight, flight);
        float lag = MathHelper.lerp(delta, previousSwing, swing);
        float beat = MathHelper.sin(seed + age * .47f) * (.17f + loose * .41f);
        joint(0, model.head, w, .41f - lag * .36f, side * .17f, side * .27f - beat * .32f);
        joint(1, model.hat, w, .41f - lag * .36f, side * .17f, side * .27f - beat * .32f);
        joint(2, model.leftArm, w, lag * .85f - .28f + beat, .12f, -.34f - loose * .88f + beat * .46f);
        joint(3, model.rightArm, w, lag * .85f + .16f - beat, -.12f, .59f + loose * .54f + beat * .72f);
        joint(4, model.leftLeg, w, lag * .53f + .23f - beat, .09f, -.09f - loose * .29f);
        joint(5, model.rightLeg, w, lag * .53f - .17f + beat, -.09f, .14f + loose * .22f);
    }

    private void joint(int index, ModelPart part, float w, float pitch, float yaw, float roll) {
        int i = index * 3;
        if (!restoring) {
            part.pitch = saved[i]; part.yaw = saved[i + 1]; part.roll = saved[i + 2];
            return;
        }
        saved[i] = part.pitch; saved[i + 1] = part.yaw; saved[i + 2] = part.roll;
        part.pitch = MathHelper.lerp(w, part.pitch, pitch);
        part.yaw = MathHelper.lerp(w, part.yaw, yaw);
        part.roll = MathHelper.lerp(w, part.roll, roll);
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(MobPortalPose.ID, (message, context) ->
                context.client().execute(() -> {
                    var world = context.client().world;
                    if (world == null || !world.getRegistryKey().getValue().equals(message.dimension())
                            || !(world.getEntityById(message.id()) instanceof MobEntity mob)
                            || !mob.getUuid().equals(message.uuid())) return;
                    cross(mob, message);
                }));
    }

    private static Quaternionf basis(float yaw, Vec3d up) {
        var basis = new Quaternionf().rotationY((180 - yaw) * MathHelper.RADIANS_PER_DEGREE);
        if (up.lengthSquared() > .5) {
            var orientation = ModelOrientation.basisRotation(yaw, ActorFrameMath.toWorld(Vec3d.fromPolar(0, yaw), up), up);
            if (orientation != null) basis.mul(orientation);
        }
        return basis;
    }

    private static void cross(MobEntity mob, MobPortalPose message) {
        var turn = new Quaternionf(message.x(), message.y(), message.z(), message.w());
        double x = mob.getLerpTargetX(), y = mob.getLerpTargetY(), z = mob.getLerpTargetZ();
        float yaw = mob.getLerpTargetYaw(), pitch = mob.getLerpTargetPitch(), head = message.headYaw();
        if (!Double.isFinite(x + y + z) || !Float.isFinite(yaw + pitch + head)
                || !(Math.abs(turn.lengthSquared() - 1) < .001f)) return;
        var pose = of(mob);
        if (pose != null) {
            // Carry both endpoints through the portal, removing the destination's built-in yaw once.
            Vec3d oldUp = ActorFrames.up(mob);
            var u = turn.transform(new Vector3f((float)oldUp.x, (float)oldUp.y, (float)oldUp.z));
            var newUp = new Vec3d(u.x, u.y, u.z);
            var change = basis(yaw, newUp).conjugate().mul(turn).mul(basis(mob.bodyYaw, oldUp));
            pose.before.premul(change).normalize();
            pose.rotation.premul(change).normalize();
        }
        mob.updateTrackedPositionAndAngles(x, y, z, yaw, pitch, 0);
        mob.updateTrackedHeadRotation(head, 0);
        mob.setPosition(x, y, z);
        mob.setYaw(yaw);
        mob.setPitch(pitch);
        mob.setHeadYaw(head);
        mob.prevX = mob.lastRenderX = x;
        mob.prevY = mob.lastRenderY = y;
        mob.prevZ = mob.lastRenderZ = z;
        mob.prevYaw = mob.bodyYaw = mob.prevBodyYaw = yaw;
        mob.prevPitch = pitch;
        mob.prevHeadYaw = head;
    }
}
