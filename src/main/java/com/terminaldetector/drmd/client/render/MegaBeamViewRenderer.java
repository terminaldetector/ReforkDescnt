package com.terminaldetector.drmd.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;

/**
 * First-person Mega Beam ribbon — white core + cyan sheath while holding fire.
 */
public final class MegaBeamViewRenderer {
	private MegaBeamViewRenderer() {}

	// Retain coordinates only. PS1 may draw the ribbon after the main world pass has ended.
	public record Beam(Vec3d eye, Vec3d look, Vec3d from, Vec3d to) {}
	private static Beam frameBeam;

	public static void register() {
		WorldRenderEvents.START.register(ctx -> {
			if (!OffscreenWorldView.busy()) frameBeam = null;
		});
		WorldRenderEvents.AFTER_TRANSLUCENT.register(MegaBeamViewRenderer::render);
		// Clear sticky flag if player stops holding without onStoppedUsing.
		com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (com.terminaldetector.drmd.client.input.DroneCombatInput.megaActive(client)){DescentClientState.megaBeamActive=true;return;}
            if (client.player == null || !client.player.isUsingItem()
					|| !(client.player.getActiveItem().getItem() instanceof DescentWeaponItem wep)
					|| !"mega_laser".equals(wep.getDef().behavior)) {
				DescentClientState.megaBeamActive = false;
			}
		});
	}

	private static boolean visible(MinecraftClient mc, ClientWorld world) {
		return world != null && mc.world == world && mc.player != null && !OffscreenWorldView.busy()
				&& (DescentClientState.megaBeamActive || isHoldingMega(mc))
				&& mc.options.getPerspective().isFirstPerson() && DescentConfig.weaponView;
	}

	public static Beam visibleBeam(ClientWorld world, Vec3d eye) {
		MinecraftClient mc = MinecraftClient.getInstance();
		return visible(mc, world) ? trace(mc, mc.gameRenderer.getCamera(), eye) : null;
	}

	private static Beam trace(MinecraftClient mc, Camera camera, Vec3d cam) {
		Vec3d look = DescentClientState.attitudeValid
				? com.terminaldetector.drmd.client.flight.ShipAttitudeClient.get().forward()
				: Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
		if (frameBeam != null && frameBeam.eye().equals(cam) && frameBeam.look().equals(look)) {
			return frameBeam;
		}
		Vec3d from = cam.add(look.multiply(0.55));
		Vec3d probe = from.add(look.multiply(96));
		var hit = mc.world.raycast(new RaycastContext(from, probe,
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
		Vec3d to = hit.getType() == HitResult.Type.MISS ? probe : hit.getPos();
		frameBeam = new Beam(cam, look, from, to);
		return frameBeam;
	}

	private static void render(WorldRenderContext ctx) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (!visible(mc, ctx.world())) return;
		if (com.terminaldetector.drmd.client.presentation.ScenePresentation.deferOverlay(ctx, MegaBeamViewRenderer::render)) return;

		Vec3d cam = ctx.camera().getPos();
		Beam path = trace(mc, ctx.camera(), cam);
		Vec3d look = path.look(), from = path.from(), to = path.to();

		Matrix4f mat = ctx.matrixStack().peek().getPositionMatrix();
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableCull();
		RenderSystem.setShader(GameRenderer::getPositionColorProgram);
		RenderSystem.depthMask(false);

		Tessellator tess = Tessellator.getInstance();
		BufferBuilder buf = tess.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);

		Vec3d right = look.crossProduct(new Vec3d(0, 1, 0));
		if (right.lengthSquared() < 1e-6) right = new Vec3d(1, 0, 0);
		right = right.normalize();
		Vec3d up = right.crossProduct(look).normalize();

		// Cyan sheath then white core — character-height thickness in view.
		beamQuad(buf, mat, cam, from, to, right, up, 0.42f, 0.20f, 0.85f, 1f, 0.55f);
		beamQuad(buf, mat, cam, from, to, right, up, 0.16f, 1f, 1f, 1f, 0.92f);

		var built = buf.endNullable();
		if (built != null) BufferRenderer.drawWithGlobalProgram(built);

		RenderSystem.depthMask(true);
		RenderSystem.enableCull();
		RenderSystem.disableBlend();
	}

	private static boolean isHoldingMega(MinecraftClient mc) {
		if (mc.player == null || !mc.player.isUsingItem()) return false;
		var item = mc.player.getActiveItem().getItem();
		return item instanceof DescentWeaponItem wep && "mega_laser".equals(wep.getDef().behavior);
	}

	private static void beamQuad(BufferBuilder buf, Matrix4f mat, Vec3d cam,
								 Vec3d from, Vec3d to, Vec3d right, Vec3d up,
								 float radius, float r, float g, float b, float a) {
		Vec3d rr = right.multiply(radius);
		Vec3d uu = up.multiply(radius * 0.85);
		quad(buf, mat, cam,
				from.add(rr).add(uu), from.subtract(rr).add(uu),
				to.subtract(rr).add(uu), to.add(rr).add(uu), r, g, b, a);
		quad(buf, mat, cam,
				from.add(rr).subtract(uu), to.add(rr).subtract(uu),
				to.subtract(rr).subtract(uu), from.subtract(rr).subtract(uu), r, g, b, a * 0.9f);
	}

	private static void quad(BufferBuilder buf, Matrix4f mat, Vec3d cam,
							 Vec3d a, Vec3d b, Vec3d c, Vec3d d,
							 float r, float g, float bl, float alpha) {
		vert(buf, mat, cam, a, r, g, bl, alpha);
		vert(buf, mat, cam, b, r, g, bl, alpha);
		vert(buf, mat, cam, c, r, g, bl, alpha);
		vert(buf, mat, cam, d, r, g, bl, alpha);
	}

	private static void vert(BufferBuilder buf, Matrix4f mat, Vec3d cam, Vec3d p,
							 float r, float g, float b, float a) {
		buf.vertex(mat, (float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z))
				.color(r, g, b, a);
	}
}
