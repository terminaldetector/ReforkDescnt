package com.terminaldetector.drmd.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.build.ScaffoldClientState;
import com.terminaldetector.drmd.world.build.ConstructLaserItem;
import com.terminaldetector.drmd.world.build.ConstructLaserTier;
import com.terminaldetector.drmd.world.build.ConstructShape;
import com.terminaldetector.drmd.world.build.ConstructShapes;
import com.terminaldetector.drmd.world.build.OrbitalConstruction;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;
import java.util.Locale;

/**
 * 6DoF construction scaffold — wireframe frame before commit, live aim ghost while holding a laser.
 */
public final class ConstructScaffoldRenderer {
	private record OrbitalPreview(ClientWorld world, ClientPlayerEntity player, List<BlockPos> cells,
			OrbitalConstruction.Admission admission, boolean locked) {}
	private static OrbitalPreview orbitalPreview;

	private ConstructScaffoldRenderer() {}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(ConstructScaffoldRenderer::updateOrbitalPreview);
		WorldRenderEvents.AFTER_TRANSLUCENT.register(ConstructScaffoldRenderer::render);
	}

	private static void updateOrbitalPreview(MinecraftClient client) {
		orbitalPreview = null;
		if (client.player == null || client.world == null || client.currentScreen != null || client.options.hudHidden) return;
		var held = client.player.getMainHandStack();
		if (!(held.getItem() instanceof ConstructLaserItem laser)
				|| ConstructLaserItem.shapeOf(held, laser.tier()) != ConstructShape.ORBITAL_ROD) return;
		var scaffold = ScaffoldClientState.INSTANCE;
		boolean locked = scaffold.active() && scaffold.shapeId().equals(ConstructShape.ORBITAL_ROD.id);
		var cells = locked ? scaffold.positions() : OrbitalConstruction.positions(client.player, laser.tier());
		var admission = OrbitalConstruction.preview(client.world, client.player, laser.tier(), cells);
		orbitalPreview = new OrbitalPreview(client.world, client.player, cells, admission, locked);
	}

	private static OrbitalPreview currentOrbitalPreview(MinecraftClient client) {
		var preview = orbitalPreview;
		return preview != null && preview.world() == client.world && preview.player() == client.player
				&& !client.options.hudHidden && client.currentScreen == null ? preview : null;
	}

	private static void render(WorldRenderContext ctx) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.world == null || ctx.matrixStack() == null
				|| com.terminaldetector.drmd.client.portal.OffscreenWorldView.busy()) return;

		ItemStack stack = mc.player.getMainHandStack();
		if (!(stack.getItem() instanceof ConstructLaserItem laser)) {
			if (!ScaffoldClientState.INSTANCE.active()) return;
		}

		Vec3d cam = ctx.camera().getPos();
		Matrix4f mat = ctx.matrixStack().peek().getPositionMatrix();
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableCull();
		RenderSystem.setShader(GameRenderer::getPositionColorProgram);
		RenderSystem.depthMask(false);
		RenderSystem.lineWidth(2.5f);

		BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);

		var orbital = currentOrbitalPreview(mc);
		if (orbital != null) {
			if (orbital.admission() != OrbitalConstruction.Admission.REQUIRES_ORBIT) {
				boolean ready = orbital.admission() == OrbitalConstruction.Admission.READY;
				var rgb = ready ? new Vector3f(.25f, .9f, 1f) : new Vector3f(1f, .25f, .25f);
				drawCells(buf, mat, cam, orbital.cells(), rgb, orbital.locked() ? .95f : .45f, 24);
			}
		} else if (ScaffoldClientState.INSTANCE.active()) {
			Vector3f rgb = colorForShape(ScaffoldClientState.INSTANCE.shapeId());
			drawCells(buf, mat, cam, ScaffoldClientState.INSTANCE.positions(), rgb, 0.95f, 220);
		} else if (stack.getItem() instanceof ConstructLaserItem laser) {
			ConstructLaserTier tier = laser.tier();
			ConstructShape shape = ConstructLaserItem.shapeOf(stack, tier);
			if (shape.usesScaffold() && shape != ConstructShape.ORBITAL_ROD) {
				List<BlockPos> ghost = ConstructShapes.resolve(mc.world, mc.player, tier, shape, false);
				drawCells(buf, mat, cam, ghost, tier.beamRgb, 0.45f, 160);
			}
		}

		var built = buf.endNullable();
		if (built != null) BufferRenderer.drawWithGlobalProgram(built);

		RenderSystem.depthMask(true);
		RenderSystem.enableCull();
		RenderSystem.disableBlend();
		RenderSystem.lineWidth(1f);
	}

	public static void caption(DrawContext context) {
		var client = MinecraftClient.getInstance();
		var preview = currentOrbitalPreview(client);
		if (preview == null) return;
		var reason = preview.admission();
		boolean ready = reason == OrbitalConstruction.Admission.READY;
		Text text = ready ? Text.translatable(preview.locked() ? "message.drmd.orbital_rod.drafted"
				: "message.drmd.orbital_rod.preview", preview.cells().size())
				: Text.translatable("message.drmd.orbital_rod." + reason.name().toLowerCase(Locale.ROOT));
		int width = client.getWindow().getScaledWidth(), height = client.getWindow().getScaledHeight();
		String line = client.textRenderer.trimToWidth(text.getString(), width - 24);
		context.drawCenteredTextWithShadow(client.textRenderer, line, width / 2,
				Math.min(height / 2 + 26, height - 60), ready ? 0x55dfff : 0xff7755);
	}

	private static Vector3f colorForShape(String shapeId) {
		return switch (shapeId == null ? "" : shapeId) {
			case "line" -> new Vector3f(0.3f, 1f, 0.35f);
			case "wall", "frame" -> new Vector3f(1f, 0.9f, 0.25f);
			case "solid", "cylinder", "stream" -> new Vector3f(0.3f, 0.6f, 1f);
			default -> new Vector3f(0.85f, 0.35f, 1f);
		};
	}

	private static void drawCells(BufferBuilder buf, Matrix4f mat, Vec3d cam,
			List<BlockPos> cells, Vector3f rgb, float alpha, int cap) {
		if (cells == null || cells.isEmpty()) return;
		int n = Math.min(cells.size(), cap);
		// For dense presets, draw every Nth cell wireframe
		int step = n > 120 ? 2 : 1;
		for (int i = 0; i < n; i += step) {
			BlockPos p = cells.get(i);
			float x = (float) (p.getX() - cam.x);
			float y = (float) (p.getY() - cam.y);
			float z = (float) (p.getZ() - cam.z);
			wireBox(buf, mat, x, y, z, rgb.x, rgb.y, rgb.z, alpha);
		}
	}

	static void wireBox(BufferBuilder buf, Matrix4f mat,
			float x, float y, float z, float r, float g, float b, float a) {
		float x1 = x + 1f, y1 = y + 1f, z1 = z + 1f;
		// bottom
		line(buf, mat, x, y, z, x1, y, z, r, g, b, a);
		line(buf, mat, x1, y, z, x1, y, z1, r, g, b, a);
		line(buf, mat, x1, y, z1, x, y, z1, r, g, b, a);
		line(buf, mat, x, y, z1, x, y, z, r, g, b, a);
		// top
		line(buf, mat, x, y1, z, x1, y1, z, r, g, b, a);
		line(buf, mat, x1, y1, z, x1, y1, z1, r, g, b, a);
		line(buf, mat, x1, y1, z1, x, y1, z1, r, g, b, a);
		line(buf, mat, x, y1, z1, x, y1, z, r, g, b, a);
		// uprights
		line(buf, mat, x, y, z, x, y1, z, r, g, b, a);
		line(buf, mat, x1, y, z, x1, y1, z, r, g, b, a);
		line(buf, mat, x1, y, z1, x1, y1, z1, r, g, b, a);
		line(buf, mat, x, y, z1, x, y1, z1, r, g, b, a);
	}

	static void line(BufferBuilder buf, Matrix4f mat,
			float x0, float y0, float z0, float x1, float y1, float z1,
			float r, float g, float b, float a) {
		buf.vertex(mat, x0, y0, z0).color(r, g, b, a);
		buf.vertex(mat, x1, y1, z1).color(r, g, b, a);
	}
}
