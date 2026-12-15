package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.weapon.projectile.MissileAppearance;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Renders the physical projectile at the same nose used by its movement sweep. */
public class ProjectileRenderer extends EntityRenderer<ProjectileEntity> {
	private static final Identifier TEXTURE = Identifier.of("minecraft", "textures/misc/white.png");
	/** Packed full-bright lightmap coordinate — a shot has to read in a dark mine, not just outdoors. */
	private static final int FULL_BRIGHT = 15728880;
	public static final int EXHAUST_RGB = 0xff9944;

	private final MineHull mineHull = new MineHull();

	public ProjectileRenderer(EntityRendererFactory.Context ctx) {
		super(ctx);
	}

	@Override
	public void render(ProjectileEntity entity, float yaw, float tickDelta, MatrixStack matrices,
					   VertexConsumerProvider consumers, int light) {
        if (com.terminaldetector.drmd.client.flight.GuidedMissileClient.isCameraProjectile(entity.getId())) return;
		int argb = 0xFF000000 | entity.getColorRgb();
		int mesh = entity.getMeshKind();
		float scale = entity.getVisualScale();

		switch (mesh) {
			case ProjectileEntity.MESH_MINE -> mineHull.draw(matrices.peek(), consumers.getBuffer(RenderLayer.getEntitySolid(TEXTURE)),
                    entity.getId(), entity.age + tickDelta, dispatcher.getSquaredDistanceToCamera(entity),
                    0, 1.25f * scale, argb, light, OverlayTexture.DEFAULT_UV, false);
            case ProjectileEntity.MESH_BOLT -> renderBolt(scale, argb, entity.getVisualVelocity(), entity.age + tickDelta, matrices, consumers);
			case ProjectileEntity.MESH_ORB -> renderOrb(scale, argb, matrices, consumers);
			case ProjectileEntity.MESH_ROCKET -> renderMissile(scale, argb, entity.getVisualVelocity(), matrices, consumers, light);
			default -> renderModel(entity, mesh, scale, argb, entity.getVisualVelocity(), tickDelta, matrices, consumers);
		}
		super.render(entity, yaw, tickDelta, matrices, consumers, light);
	}

	private void renderOrb(float scale, int argb, MatrixStack matrices, VertexConsumerProvider consumers) {
		float radius = .36f * Math.max(.55f, scale);
		matrices.push();
		matrices.multiply(dispatcher.getRotation());
		var entry = matrices.peek();
		var buffer = consumers.getBuffer(ShotRenderLayers.GLOW);
		billboard(buffer, entry, radius * 2, radius * 2, argb, .4f);
		billboard(buffer, entry, radius, radius, argb, .8f);
		billboard(buffer, entry, radius * .5f, radius * .5f, whiten(argb), 1);
		matrices.pop();
	}

	private void renderBolt(float scale, int argb, Vec3d velocity, float age,
								   MatrixStack matrices, VertexConsumerProvider consumers) {
		float radius = .12f * Math.max(.55f, scale);
		double speed = velocity.length();
		var buffer = consumers.getBuffer(ShotRenderLayers.GLOW);
		if (speed < 1e-4) {
			matrices.push();
			matrices.multiply(dispatcher.getRotation());
			billboard(buffer, matrices.peek(), radius, radius, argb, .7f);
			matrices.pop();
			return;
		}
		Vec3d direction = velocity.multiply(1 / speed);
		double length = boltLength(speed, age);
		var entry = matrices.peek();
		// Use the camera's location to choose the ribbon plane. The long axis stays in world space.
		Vector3f relative = entry.getPositionMatrix().getTranslation(new Vector3f());
		Vec3d side = direction.crossProduct(new Vec3d(relative.x, relative.y, relative.z)).normalize();
		if (side.lengthSquared() < 1e-8) {
			side = direction.crossProduct(Math.abs(direction.y) < .9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0)).normalize();
		}
		if (length > 1e-4) {
			Vec3d tail = direction.multiply(-length);
			ribbon(buffer, entry, tail, side.multiply(radius * 1.9f), argb, .58f);
			ribbon(buffer, entry, tail.multiply(.83), side.multiply(radius * .76f), whiten(argb), 1);
		}
		// A cap perpendicular to velocity remains visible head-on. All four corners are on the sweep plane.
		matrices.push();
		orient(matrices, direction);
		billboard(buffer, matrices.peek(), radius * 1.8f, radius * 1.8f, argb, .58f);
		billboard(buffer, matrices.peek(), radius * .8f, radius * .8f, whiten(argb), 1);
		matrices.pop();
	}

	private static void ribbon(VertexConsumer buffer, MatrixStack.Entry entry, Vec3d tail,
							   Vec3d side, int argb, float alpha) {
		var m = entry.getPositionMatrix();
		float r = ((argb >> 16) & 255) / 255f;
		float g = ((argb >> 8) & 255) / 255f;
		float b = (argb & 255) / 255f;
		blobVertex(buffer, m, (float)(tail.x - side.x), (float)(tail.y - side.y), (float)(tail.z - side.z), r, g, b, alpha, 0, 0);
		blobVertex(buffer, m, (float)-side.x, (float)-side.y, (float)-side.z, r, g, b, alpha, 1, 0);
		blobVertex(buffer, m, (float)side.x, (float)side.y, (float)side.z, r, g, b, alpha, 1, 1);
		blobVertex(buffer, m, (float)(tail.x + side.x), (float)(tail.y + side.y), (float)(tail.z + side.z), r, g, b, alpha, 0, 1);
	}

	/** Camera-facing glow for short FX, or the end cap of an already oriented projectile. */
	static void billboard(VertexConsumer vc, MatrixStack.Entry entry,
								  float len, float wide, int argb, float alpha) {
		float r = ((argb >> 16) & 255) / 255f;
		float g = ((argb >> 8) & 255) / 255f;
		float b = (argb & 255) / 255f;
		var m = entry.getPositionMatrix();
		blobVertex(vc, m, -len, -wide, 0, r, g, b, alpha, 0, 0);
		blobVertex(vc, m, len, -wide, 0, r, g, b, alpha, 1, 0);
		blobVertex(vc, m, len, wide, 0, r, g, b, alpha, 1, 1);
		blobVertex(vc, m, -len, wide, 0, r, g, b, alpha, 0, 1);
	}

	private static void blobVertex(VertexConsumer vc, org.joml.Matrix4f m, float x, float y, float z,
								   float r, float g, float b, float a, float u, float v) {
		vc.vertex(m, x, y, z).color(r, g, b, a).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(0, 0, 1);
	}

	/** Shared geometry for the visible glow and its world-space lighting. */
	public static double boltLength(double speed, float age) {
		return Math.min(Math.max(0, age) * speed, MathHelper.clamp(speed * .33, .16, 2.4));
	}

	public static Vec3d missileDirection(Vec3d velocity) {
		return velocity.lengthSquared() > 1e-8 ? velocity.normalize() : new Vec3d(0, 0, 1);
	}

	private static float missileSize(float scale) {
		return .59f * scale;
	}

	public static Vec3d exhaustOffset(float scale, Vec3d direction) {
		return direction.multiply((MissileMesh.TAIL - .24) * missileSize(scale));
	}

	private void renderMissile(float scale, int argb, Vec3d velocity, MatrixStack matrices,
							   VertexConsumerProvider consumers, int light) {
		float size = missileSize(scale);
		var appearance = MissileAppearance.fromColor(argb & 0xffffff);
		Vec3d direction = missileDirection(velocity);

		matrices.push();
		orient(matrices, direction);
		MissileMesh.draw(matrices.peek(), consumers, size, appearance, light, OverlayTexture.DEFAULT_UV);
		matrices.pop();

		// Locate the exhaust behind the nozzle instead of washing out the casing.
		matrices.push();
		Vec3d exhaust = exhaustOffset(scale, direction);
		matrices.translate(exhaust.x, exhaust.y, exhaust.z);
		matrices.multiply(dispatcher.getRotation());
		var entry = matrices.peek();
		var buffer = consumers.getBuffer(ShotRenderLayers.GLOW);
		billboard(buffer, entry, .32f * size, .32f * size, 0xff000000 | EXHAUST_RGB, .62f);
		billboard(buffer, entry, .15f * size, .15f * size, 0xffffddaa, 1);
		matrices.pop();
	}

	private static void orient(MatrixStack matrices, Vec3d direction) {
		matrices.multiply(new Quaternionf().rotationTo(0, 0, 1, (float)direction.x, (float)direction.y, (float)direction.z));
	}

	private void renderModel(ProjectileEntity entity, int mesh, float scale, int argb, Vec3d vel,
							 float tickDelta, MatrixStack matrices, VertexConsumerProvider consumers) {
		matrices.push();
		if (vel.lengthSquared() > 1e-6) orient(matrices, vel.normalize());
		float s = .22f * scale;
		if (mesh == ProjectileEntity.MESH_DRILL) {
			body(matrices, consumers, s * .55f, s * .55f, s * 2.8f, 0, argb);
			body(matrices, consumers, s * .95f, s * .95f, s * .7f, s * 1.2f, 0xffffaa33);
		} else {
			body(matrices, consumers, s * 1.5f, s * 1.5f, s * 1.5f, 0, argb);
			float pulse = .55f + .45f * MathHelper.sin((entity.age + tickDelta) * .45f);
			body(matrices, consumers, s * 2.1f * pulse, s * .35f, s * .35f, 0, brighten(argb));
			body(matrices, consumers, s * .35f, s * 2.1f * pulse, s * .35f, 0, brighten(argb));
			body(matrices, consumers, s * .35f, s * .35f, s * 2.1f * pulse, 0, brighten(argb));
		}
		matrices.pop();
	}

	/** An axis-aligned box of the given half-extents, pushed {@code forward} down the round's nose. */
	private static void body(MatrixStack matrices, VertexConsumerProvider consumers,
							 float hx, float hy, float hz, float forward, int argb) {
		matrices.push();
		matrices.translate(0, 0, forward);
		drawBox(matrices, consumers, hx, hy, hz, argb);
		matrices.pop();
	}

	private static int brighten(int argb) {
		int a = (argb >> 24) & 255;
		int r = Math.min(255, ((argb >> 16) & 255) + 40);
		int g = Math.min(255, ((argb >> 8) & 255) + 40);
		int b = Math.min(255, (argb & 255) + 40);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	/** Push a colour most of the way to white, keeping a trace of its hue. */
	private static int whiten(int argb) {
		int a = (argb >> 24) & 255;
		int r = 255 - (255 - ((argb >> 16) & 255)) / 4;
		int g = 255 - (255 - ((argb >> 8) & 255)) / 4;
		int b = 255 - (255 - (argb & 255)) / 4;
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	private static void drawBox(MatrixStack matrices, VertexConsumerProvider consumers,
								float hx, float hy, float hz, int argb) {
		var entry = matrices.peek();
		// Quads, into a layer built for them. This was RenderLayer.getDebugFilledBox() (a
		// TRIANGLE_STRIP layer — six quads' worth of vertices fed to a strip is not six faces, it is
		// a run of degenerate slivers), then RenderLayer.getDebugQuads() — still a debug-only layer,
		// and per CockpitRenderer's own finding, one that "often never appears under TLauncher /
		// sodium-class pipelines". RenderLayer.getEntitySolid is the ordinary layer any hand-built
		// cube geometry in this codebase draws through — nothing rocket-casing-specific about it.
		//
		// Solid, and with each face's own outward normal. Recomputing the winding of the coordinates
		// below (cross product of each face's own edges) shows all six *are* wound consistently
		// outward — the "not wound consistently" claim this comment used to make was stale, left over
		// from before these coordinates were last touched. What's actually unresolved is the other
		// half of the question: whether getEntitySolid culls backfaces at all in this MC/Forge
		// version's RenderPhase setup, and if so, which winding it treats as front — this project has
		// no decompiled Minecraft source and no live client available to check either way. See quad()
		// below for how that is made not to matter.
		VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntitySolid(TEXTURE));
		float a = ((argb >> 24) & 255) / 255f;
		float r = ((argb >> 16) & 255) / 255f;
		float g = ((argb >> 8) & 255) / 255f;
		float b = (argb & 255) / 255f;
		float x0 = -hx, y0 = -hy, z0 = -hz;
		float x1 = hx, y1 = hy, z1 = hz;
		quad(vc, entry, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a, 0, -1, 0);
		quad(vc, entry, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, a, 0, 1, 0);
		quad(vc, entry, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, r, g, b, a, 0, 0, -1);
		quad(vc, entry, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a, 0, 0, 1);
		quad(vc, entry, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a, -1, 0, 0);
		quad(vc, entry, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r, g, b, a, 1, 0, 0);
	}

	/**
	 * Emits each face in both winding orders. Whichever convention getEntitySolid actually culls
	 * against — if it culls at all, which this environment cannot check either way (see drawBox) —
	 * one ordering is front-facing and survives; the other is back-facing and gets dropped. If
	 * culling turns out to be off entirely, both orderings draw: same four corners, same colour,
	 * landing on identical depth, so the second pass paints over the first rather than showing as a
	 * seam. Either way the face is fully visible; there is no ordering under which it goes missing.
	 *
	 * <p>Doubles the vertex count per box — not a cost worth trading the certainty for at this scale
	 * (a handful of small boxes per round, never many rounds at once). A custom RenderLayer.of(...)
	 * with its own Cull phase forced off would only need one winding, but that API has no precedent
	 * anywhere in this codebase and could not be compiled or run here to get right; worth revisiting
	 * later against real CI, on its own, not as a precondition for the box rendering at all.
	 */
	private static void quad(VertexConsumer vc, MatrixStack.Entry entry,
							 float x0, float y0, float z0, float x1, float y1, float z1,
							 float x2, float y2, float z2, float x3, float y3, float z3,
							 float r, float g, float b, float a, float nx, float ny, float nz) {
		var m = entry.getPositionMatrix();
		vc.vertex(m, x0, y0, z0).color(r, g, b, a).texture(0, 0).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x1, y1, z1).color(r, g, b, a).texture(1, 0).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x2, y2, z2).color(r, g, b, a).texture(1, 1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x3, y3, z3).color(r, g, b, a).texture(0, 1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x0, y0, z0).color(r, g, b, a).texture(0, 0).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x3, y3, z3).color(r, g, b, a).texture(0, 1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x2, y2, z2).color(r, g, b, a).texture(1, 1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
		vc.vertex(m, x1, y1, z1).color(r, g, b, a).texture(1, 0).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(nx, ny, nz);
	}

	@Override
	public Identifier getTexture(ProjectileEntity entity) {
		return TEXTURE;
	}
}
