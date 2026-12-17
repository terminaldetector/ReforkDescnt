package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.network.TerrainImpactSync;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.world.WorldRules;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.layer.WorldLayer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

/**
 * Pyro GX tactical 3D terrain map (Overlord Vertor–style volumetric scanner).
 * Toggle with Tab+H while piloting Pyro GX (or with 6DoF on as fallback).
 *
 * Isometric heightfield of nearby columns in ship-local axes + macro markers.
 */
public final class TerrainMap3d {
	private static final int GRID = 28;          // samples per side
	private static final int STEP = 3;           // blocks between samples
	static final int PANEL_W = 220;
	private static final int PANEL_H = 160;

	private static final LocalTerrainSections SECTIONS = new LocalTerrainSections();
	private static TerrainImpactSync.Snapshot impactMap;
	private static boolean open;
	private static int[][] heights;              // relative Y to player
	private static byte[][] kinds;               // 0 air/void, 1 solid, 2 liquid, 3 industrial
	private static int scanAge;
	private static float yawView;
	private static final long[] PROJECTED = new long[GRID * GRID];
	private static BlockPos scanOrigin;

	private TerrainMap3d() {}

	public static boolean isOpen() { return open; }

	public static void toggle(boolean controlAtPress) {
		if (InfrastructureNavigation.openPicker(MinecraftClient.getInstance(),controlAtPress)) {
			open = false;
			return;
		}
		open = !open;
		if (open) {
			scanAge = 999;
			MinecraftClient mc = MinecraftClient.getInstance();
			if (mc.player != null) {
				mc.player.sendMessage(Text.translatable("message.drmd.map_on"), true);
			}
		} else {
			MinecraftClient mc = MinecraftClient.getInstance();
			if (mc.player != null) {
				mc.player.sendMessage(Text.translatable("message.drmd.map_off"), true);
			}
		}
	}

	public static void close() { open = false; scanOrigin = null; SECTIONS.clear(); impactMap = null; InfrastructureNavigation.reset(); }

	public static void registerImpactMarkers() {
		ClientPlayNetworking.registerGlobalReceiver(TerrainImpactSync.Snapshot.ID, (payload, context) -> {
			var connection = context.client().getNetworkHandler();
			context.client().execute(() -> {
				if (connection != null && connection == context.client().getNetworkHandler()) impactMap = payload;
			});
		});
	}

	static boolean usesLocalSections(MinecraftClient mc) {
		return mc.player.getY() >= ContinuumAltitudeProfile.END_START_Y && ContinuumAltitudeProfile.applies(mc.world);
	}

	static LocalTerrainSections sections(MinecraftClient mc) {
		SECTIONS.update(mc.world, mc.player.getBlockPos(), open);
		return SECTIONS;
	}

	/** On foot the same chord opens the Continuum route picker only. */
	public static boolean canUse(ClientPlayerEntity player) {
		if (player == null) return false;
		if (player.getVehicle() instanceof PyroShipEntity) return true;
		return DescentClientState.enabled || PlanetScale.of(player.getWorld()) != null;
	}

	public static void tick(MinecraftClient mc) {
		if (mc.player == null || mc.world == null) {
			close();
			return;
		}
		InfrastructureNavigation.tick(mc);
		if (!open) return;
		if (!DescentClientState.enabled && !(mc.player.getVehicle() instanceof PyroShipEntity)) {
			open = false;
			return;
		}
		if (usesLocalSections(mc)) {
			sections(mc);
			return;
		}
		// Live yaw every tick so the mesh turns with the hull without a full rescan.
		if (DescentClientState.attitudeValid) {
			yawView = ShipAttitudeClient.get().yawDegrees();
		} else {
			yawView = mc.player.getYaw();
		}
		scanAge++;
		// Slower + lighter during hard rolls; heightmap-only (no vertical solid hunt).
		int period = Math.abs(ShipAttitudeClient.rollSpeed()) > 90f ? 16 : 10;
		if (scanAge < period && scanOrigin != null
				&& scanOrigin.isWithinDistance(mc.player.getBlockPos(), GRID * STEP / 4.0)) return;
		scanAge = 0;
		rescan(mc.world, mc.player);
	}

	private static void rescan(World world, ClientPlayerEntity player) {
		if (heights == null) {
			heights = new int[GRID][GRID];
			kinds = new byte[GRID][GRID];
		}
		BlockPos origin = player.getBlockPos();
		scanOrigin = origin.toImmutable();
		int half = (GRID * STEP) / 2;
		BlockPos.Mutable m = new BlockPos.Mutable();
		for (int ix = 0; ix < GRID; ix++) {
			for (int iz = 0; iz < GRID; iz++) {
				int wx = origin.getX() - half + ix * STEP;
				int wz = origin.getZ() - half + iz * STEP;
				if (!world.isChunkLoaded(wx >> 4, wz >> 4)) {
					heights[ix][iz] = 0;
					kinds[ix][iz] = 0;
					continue;
				}
				// NO_LEAVES is a server heightmap. On the client it can read the
				// dimension floor. Use the transmitted solid/fluid surface.
				int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING, wx, wz);
				heights[ix][iz] = top - origin.getY();
				m.set(wx, Math.max(world.getBottomY(), top - 1), wz);
				BlockState st = world.getBlockState(m);
				if (st.isOf(Blocks.WATER) || st.isOf(Blocks.LAVA)) kinds[ix][iz] = 2;
				else if (st.isOf(Blocks.BEACON) || st.isOf(Blocks.LODESTONE) || st.isOf(Blocks.IRON_BLOCK)
						|| st.isOf(Blocks.COPPER_BLOCK) || st.isOf(Blocks.SEA_LANTERN)) kinds[ix][iz] = 3;
				else if (st.isAir()) kinds[ix][iz] = 0;
				else kinds[ix][iz] = 1;
			}
		}
	}

	public static void render(DrawContext ctx, MinecraftClient mc) {
		if (!open || mc.player == null) return;
		boolean local = usesLocalSections(mc);
		if (!local && scanOrigin == null) return;
		int sw = mc.getWindow().getScaledWidth();
		int sh = mc.getWindow().getScaledHeight();
		int px = sw - PANEL_W - 10;
		int py = sh / 2 - PANEL_H / 2;

		// Panel
		ctx.fill(px - 2, py - 14, px + PANEL_W + 2, py + PANEL_H + 2, 0xEB000810);
		ctx.fill(px - 2, py - 14, px + PANEL_W + 2, py - 13, FlightPalette.current().primary());
		ctx.fill(px - 2, py + PANEL_H + 1, px + PANEL_W + 2, py + PANEL_H + 2, FlightPalette.current().primary());
		ctx.drawText(mc.textRenderer, Text.translatable("hud.drmd.map_header"), px, py - 11, FlightPalette.current().primary(), false);
		ctx.drawText(mc.textRenderer, Text.literal("Tab+H"), px + PANEL_W - 36, py - 11, FlightPalette.current().muted(), false);

		if (hasImpacts(mc)) {
			var newest = impactMap.markers().getLast().contact();
			ctx.drawText(mc.textRenderer, Text.translatable("hud.drmd.impact_xyz",
					newest.getX(), newest.getY(), newest.getZ()), px, py - 23, FlightPalette.current().alert(), true);
		}
		if (local) {
			drawLocalSections(ctx, mc, px, py);
			return;
		}

		ctx.draw(() -> drawMesh(ctx, mc, px, py));

		var layer = WorldRules.practicalLayer(mc.player.getY());
		ctx.drawText(mc.textRenderer, Text.literal(WorldRules.biomeLabel(layer)), px + 4, py + PANEL_H - 10, FlightPalette.current().muted(), false);
		String mode = mc.player.getVehicle() instanceof PyroShipEntity ? "PILOT" : "LINK";
		ctx.drawText(mc.textRenderer, Text.literal(mode), px + PANEL_W - 28, py + PANEL_H - 10, FlightPalette.current().primary(), false);
	}

	private static void drawMesh(DrawContext ctx, MinecraftClient mc, int px, int py) {
		float yaw = yawView * ((float) Math.PI / 180f);
		float cos = MathHelper.cos(yaw);
		float sin = MathHelper.sin(yaw);
		// Isometric projection factors
		float sx = 4.65f;
		float sy = 2.05f;
		int ox = px + PANEL_W / 2;
		int oy = py + PANEL_H / 2 - 3;

		ShipAttitude att = DescentClientState.attitudeValid ? ShipAttitudeClient.get() : null;
		Vec3d up = att != null ? att.up() : new Vec3d(0, 1, 0);

		// The survey is fixed in world coordinates between scans. Project each
		// shared vertex once and keep impact markers in the same pilot frame.
		var pilot = mc.player.getBlockPos();
		float shiftX = (scanOrigin.getX() - pilot.getX()) / (float)STEP;
		float shiftZ = (scanOrigin.getZ() - pilot.getZ()) / (float)STEP;
		int shiftY = scanOrigin.getY() - pilot.getY();
		int ground = heights[GRID / 2][GRID / 2] + shiftY;
		int offset = HudRaster.heightOffset(ground);
		for (int ix = 0; ix < GRID; ix++) {
			for (int iz = 0; iz < GRID; iz++) {
				PROJECTED[ix * GRID + iz] = project(ix + shiftX, iz + shiftZ,
						heights[ix][iz] + shiftY - offset, cos, sin, sx, sy, ox, oy);
			}
		}
		HudRaster.Fill out = ctx::fill;
		for (int ix = 0; ix < GRID; ix++) {
			for (int iz = 0; iz < GRID; iz++) {
				if (kinds[ix][iz] == 0) continue;
				int index = ix * GRID + iz;
				int col = colorFor(kinds[ix][iz], heights[ix][iz] + shiftY - ground, up.y);
				if (ix + 1 < GRID && kinds[ix+1][iz] != 0)
					line(out, PROJECTED[index], PROJECTED[index + GRID], col, px, py);
				if (iz + 1 < GRID && kinds[ix][iz+1] != 0)
					line(out, PROJECTED[index], PROJECTED[index + 1], col, px, py);
			}
		}

		// Player pip at center
		if (hasImpacts(mc)) {
			var center = mc.player.getBlockPos();
			for (var marker : impactMap.markers()) {
				var contact = marker.contact();
				int dx = contact.getX() - center.getX(), dz = contact.getZ() - center.getZ();
				if (Math.abs(dx) >= GRID * STEP / 2 || Math.abs(dz) >= GRID * STEP / 2) continue;
				var point = project(GRID / 2f + dx / (float)STEP, GRID / 2f + dz / (float)STEP,
						contact.getY() - center.getY() - offset, cos, sin, sx, sy, ox, oy);
				int x = (int)(point >> 32), y = (int)point;
				if (x > px && x < px + PANEL_W - 1 && y > py && y < py + PANEL_H - 1)
					ctx.fill(x-1, y-1, x+2, y+2, FlightPalette.current().alert());
			}
		}

		// A capped height difference keeps distant ground on the chart.
		int floorY = oy - (int)((ground - offset) * 0.45f);
		if (kinds[GRID / 2][GRID / 2] != 0)
			ctx.fill(ox, Math.min(oy, floorY), ox + 1, Math.max(oy, floorY) + 1, FlightPalette.current().secondary());
		ctx.fill(ox - 2, oy - 2, ox + 3, oy + 3, 0xFFFFFFFF);
		ctx.fill(ox - 1, oy - 5, ox + 2, oy - 2, FlightPalette.current().primary());
	}

	private static void drawLocalSections(DrawContext ctx, MinecraftClient mc, int x, int y) {
		var scan = sections(mc);
		var center = mc.player.getBlockPos();
		var pos = new BlockPos.Mutable();
		int pixel = 4;
		int side = LocalTerrainSections.SIDE;
		var layer = WorldLayer.display(mc.world, mc.player.getPos());
		ctx.drawText(mc.textRenderer, layer.title(), x + 4, y + 7, FlightPalette.current().secondary(), false);
		for (var plane : LocalTerrainSections.Plane.values()) {
			int left = x + 4 + plane.ordinal() * (side * pixel + 4);
			int top = y + 39;
			ctx.drawText(mc.textRenderer, Text.literal(plane.name()), left, top - 12, FlightPalette.current().secondary(), false);
			ctx.draw(() -> {
				for (int v = 0; v < side; v++) {
					int run = 0, color = 0;
					for (int u = 0; u <= side; u++) {
						int next = 0;
						if (u < side) {
							LocalTerrainSections.samplePosition(plane, center, u, v, pos);
							next = scan.color(plane, pos.getX(), pos.getY(), pos.getZ());
						}
						if (run < u && next != color) {
							ctx.fill(left + run * pixel, top + v * pixel, left + u * pixel, top + (v + 1) * pixel, color);
							run = u;
						}
						color = next;
					}
				}
				if (hasImpacts(mc)) {
					for (var marker : impactMap.markers()) {
						var contact = marker.contact();
						int index = LocalTerrainSections.sampleIndex(plane, contact.getX() - center.getX(),
								contact.getY() - center.getY(), contact.getZ() - center.getZ());
						if (index < 0) continue;
						int u = left + index % side * pixel, v = top + index / side * pixel;
						ctx.fill(u, v, u+pixel, v+pixel, FlightPalette.current().alert());
					}
				}
				int mid = side / 2 * pixel + 1;
				ctx.fill(left + mid, top + mid, left + mid + 2, top + mid + 2, FlightPalette.current().text());
			});
		}
		ctx.drawText(mc.textRenderer, Text.translatable("hud.drmd.local_sections"), x + 4, y + 116, FlightPalette.current().secondary(), false);
		ctx.fill(x + 4, y + 132, x + 12, y + 140, LocalTerrainSections.UNKNOWN);
		ctx.drawText(mc.textRenderer, Text.translatable("hud.drmd.unobserved"), x + 15, y + 132, FlightPalette.current().muted(), false);
	}

	private static boolean hasImpacts(MinecraftClient mc) {
		return impactMap != null && !impactMap.markers().isEmpty() && mc.world != null
				&& impactMap.world().equals(mc.world.getRegistryKey().getValue());
	}

	private static long project(float ix, float iz, int h, float cos, float sin, float sx, float sy, int ox, int oy) {
		float cx = (ix - GRID / 2f) * STEP;
		float cz = (iz - GRID / 2f) * STEP;
		float rx = cx * cos - cz * sin;
		float rz = cx * sin + cz * cos;
		int x = ox + (int) ((rx - rz) * sx * 0.22f);
		int y = oy + (int) ((rx + rz) * sy * 0.22f - h * 0.45f);
		return ((long)x << 32) | (y & 0xffffffffL);
	}

	private static int colorFor(byte kind, int h, double upY) {
		// Dimmer when ship is inverted (up.y < 0) — still readable
		int alpha = upY < -0.3 ? 0xAA000000 : 0xFF000000;
		return switch (kind) {
			case 2 -> alpha | 0x4488FF;
			case 3 -> alpha | 0xFFAA44;
			case 0 -> alpha | 0x224433;
			default -> {
				int g = MathHelper.clamp(158 + h * 4, 76, 246);
				yield alpha | (g << 8) | 0x330000 | MathHelper.clamp(104 + h * 2, 60, 180);
			}
		};
	}

	private static void line(HudRaster.Fill out, long a, long b, int color, int px, int py) {
		HudRaster.segment(out, (int)(a >> 32), (int)a, (int)(b >> 32), (int)b, color,
				px, py, PANEL_W, PANEL_H);
	}
}
