package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.input.DroneCombatInput;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.inventory.FlightRack;
import com.terminaldetector.drmd.client.flight.DescentCamera;
import com.terminaldetector.drmd.client.planet.PendingImpactMap;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.energy.EnergySystem;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.flight.AfterburnerTiers;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.weapon.registry.ArsenalCatalog;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.render.CockpitRenderer;
import com.terminaldetector.drmd.client.render.WeaponViewRenderer;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.bombardment.BombardmentItems;
import com.terminaldetector.drmd.world.bombardment.OrdnanceType;
import com.terminaldetector.drmd.world.layer.WorldLayer;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.util.Language;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Flight data shares one scaled coordinate system. The chart, vanilla UI and 3D sill own theirs. */
public final class DescentHud {
	private static FlightPalette colors;
	private static final int SIDE_MARGIN = 8;
	private static final int COLUMN = 120;

	private static final ArrayDeque<CombatNotice> LOG = new ArrayDeque<>();
	private static net.minecraft.client.world.ClientWorld hudWorld;
	private static net.minecraft.client.network.ClientPlayerEntity hudPlayer;
	private static int lastTargetId = -1;
	private static boolean shieldCritical;
	private static boolean afterburnerEngaged;

	private record CombatNotice(Text message, boolean critical, long expires) {}

	private DescentHud() {}

	public static void pushLog(String line) {
		pushNotice(Text.literal(line), line.contains("critical") || line.contains("Direct hit"));
	}

	private static void pushNotice(Text message, boolean critical) {
		var world = MinecraftClient.getInstance().world;
		if (world == null) return;
		if (!LOG.isEmpty() && LOG.peekFirst().message().equals(message)) LOG.removeFirst();
		LOG.addFirst(new CombatNotice(message, critical, world.getTime() + 120));
		while (LOG.size() > 3) LOG.removeLast();
	}

	private static void bind(MinecraftClient mc) {
		if (hudWorld != mc.world || hudPlayer != mc.player) {
			hudWorld = mc.world;
			hudPlayer = mc.player;
			LOG.clear();
			lastTargetId = -1;
			shieldCritical = false;
			afterburnerEngaged = false;
			mapAnchored = false;
			lastMapTick = Long.MIN_VALUE;
			contactStamp = targetStamp = Long.MIN_VALUE;
			contactCache = List.of();
			targetCache = null;
			reserveTick = Long.MIN_VALUE;
			lastShown = null;
		}
	}

	public static void render(DrawContext ctx, float tickDelta) {
		var mc = MinecraftClient.getInstance();
		bind(mc);
		if (mc.player == null || mc.world == null || mc.options.hudHidden || mc.currentScreen != null) return;
		colors = FlightPalette.current();
		int width = mc.getWindow().getScaledWidth(), height = mc.getWindow().getScaledHeight();
		if (!DescentClientState.enabled || !DescentConfig.hud) {
			int top = renderReactorSyncStrip(ctx, mc, width) ? 22 : SIDE_MARGIN;
			InfrastructureNavigation.draw(ctx, mc, top, tickDelta);
			return;
		}
		if (!DescentCamera.ownsView()) return;
		float scale = DescentConfig.hudScale;
		int sw = Math.round(width / scale), sh = Math.round(height / scale);
		boolean chart = TerrainMap3d.isOpen();
		ctx.getMatrices().push();
		try {
			ctx.getMatrices().scale(scale, scale, 1f);
			int top = renderReactorSyncStrip(ctx, mc, sw) ? 22 : SIDE_MARGIN;
			if (WeaponViewRenderer.hasCassette(mc)) top = Math.max(top, Math.round(sh * .075f));
            top = InfrastructureNavigation.draw(ctx, mc, top, tickDelta, sw);
			maybeCombatLog(mc);
			if (chart) {
				if (width > TerrainMap3d.PANEL_W + (COLUMN + SIDE_MARGIN) * scale * 2) {
					var pos = mc.player.getPos();
					int next = drawFlightStatus(ctx, mc, SIDE_MARGIN, top, WorldLayer.display(mc.world, pos));
					drawCoords(ctx, mc, SIDE_MARGIN, next + 3, ContinuumAltitudeProfile.applies(mc.world)
							? SkyContinuum.sample(mc.world, pos) : null);
				}
			} else {
				drawFlight(ctx, mc, sw, sh, top, scale);
			}
		} finally {
			ctx.getMatrices().pop();
		}
		if (chart) TerrainMap3d.render(ctx, mc);
	}

	private static void drawFlight(DrawContext ctx, MinecraftClient mc, int sw, int sh, int top, float scale) {
		List<Entity> contacts = scanContacts(mc);
		TargetInfo target = resolveTarget(mc);
		var pos = mc.player.getPos();
		var layer = WorldLayer.display(mc.world, pos);
		var air = ContinuumAltitudeProfile.applies(mc.world) ? SkyContinuum.sample(mc.world, pos) : null;
		var environment = FlightEnvironment.sample(mc, layer, air);
		int cx = sw / 2, cy = sh / 2;
		int centre = sw - 2 * (SIDE_MARGIN + COLUMN + 6);
		int lx = SIDE_MARGIN, rx = sw - SIDE_MARGIN - COLUMN;
		boolean console = CockpitRenderer.visible(mc);
		int lower = sh - SIDE_MARGIN;
		// Reserve both pods if a side column reaches them, and the vanilla hotbar on narrow displays.
		float recess = mc.player.getOffHandStack().isEmpty() ? 96 : 122;
		int gap = console ? (int)(recess / scale + sh * .26f) : (int)(recess / scale);
		if (cx - gap < COLUMN + SIDE_MARGIN + 3)
			lower -= Math.max((int)((console ? .12f : 0f) * sh), (int)(47 / scale));

		if (WeaponViewRenderer.standardMounts(mc)) lower = Math.min(lower, sh - SIDE_MARGIN - Math.round(.155f * sh));
		int left = drawFlightStatus(ctx, mc, lx, top, layer) + 4;
		left = drawEnvironment(ctx, mc, lx, left, environment) + 4;
		if (target != null && left + 28 < lower)
			left = drawTargetPanel(ctx, mc, lx, left, target) + 4;
		while (!LOG.isEmpty() && LOG.peekLast().expires() <= mc.world.getTime()) LOG.removeLast();
		int logH = Math.min(LOG.size(), (lower - left - 6) / 10) * 10;
		if (logH > 0) {
			drawCombatLog(ctx, mc, lx, left, COLUMN, logH + 6);
			left += logH + 10;
		}
		int coordsH = air == null ? 36 : 46;
		if (lower - left >= coordsH) {
			lower -= coordsH;
			drawCoords(ctx, mc, lx, lower, air);
			lower -= 4;
		}
		if (lower - left >= MAP_H && (layer.hasTerrainBiome() || TerrainMap3d.usesLocalSections(mc)))
			drawMinimap(ctx, mc, lx, lower - MAP_H, contacts);

		int right = drawDefense(ctx, mc, rx, top, COLUMN) + 4;
		right = drawWeapons(ctx, mc, rx, right, COLUMN) + 4;
		// Only a real selected payload gets a detail card.
		var held = shownArmament(mc).getItem();
		long now = mc.world.getTime();
		if (lastShown != held || lastSelection > now) {
			lastShown = held;
			lastSelection = now;
		}
		// Full specifications are useful when selecting a module. Under way the
		// persistent binding, type and available resource already identify it.
		boolean detail = now - lastSelection < 80 || DescentClientState.speed < 2;
		int camera = com.terminaldetector.drmd.client.flight.GuidedMissileClient.drawInstrument(
				ctx, rx, right, COLUMN, (int)(sh * .83f) - right);
		if (camera > 0) {
			right += camera + 4;
		} else if (detail && (held instanceof DescentWeaponItem || held instanceof BombardmentItems.BombBayItem)
				&& right + 58 <= sh * .83f) {
			drawOrdnanceCard(ctx, mc, rx, right, COLUMN);
			right += 62;
		}
		boolean scope = !console || !DescentConfig.cockpitInstruments;
		if (scope && right + 80 < sh * .87f) {
			drawRadar(ctx, mc, sw - SIDE_MARGIN - 68, right, 60, contacts);
		} else if (!DescentClientState.radar) {
			tag(ctx, mc, sw - SIDE_MARGIN - 34, right, Language.getInstance().get("hud.drmd.status.radar_off"), colors.primary());
		}

		int banner = top;
		if (target != null && target.hpMax > 0 && centre >= 96) {
			drawTargetBar(ctx, mc, cx, banner, Math.min(centre, 158), target);
			banner += 27;
		}
		if (!environment.warning().isEmpty()) {
			tag(ctx, mc, cx, banner, environment.warning(), environment.urgent() ? colors.alert() : colors.primary());
			banner += 16;
		}
		if (DescentClientState.gravityFactor > .05f) {
			Text warning = DescentClientState.gravityFactor >= 1f ? Text.translatable("hud.drmd.gravity_active")
					: Text.translatable("hud.drmd.gravity_ramp", Math.round(DescentClientState.gravityFactor * 100));
			if (centre < mc.textRenderer.getWidth(warning)+12) warning = Text.translatable("hud.drmd.gravity_short");
			if (centre >= mc.textRenderer.getWidth(warning)+12) tag(ctx, mc, cx, banner, warning.getString(), colors.primary());
		}
		drawReticle(ctx, cx, cy, target);
		if (centre >= 114) drawAttitudeLadder(ctx, cx, cy);
	}

	private static void tag(DrawContext ctx, MinecraftClient mc, int cx, int y, String label, int color) {
		int half = (mc.textRenderer.getWidth(label) + 1) / 2;
		panel(ctx, cx - half - 5, y, half*2 + 10, 14);
		line(ctx, mc, cx - half, y + 3, label, color);
	}

    public static float commandedThrust() {
        var forward = com.terminaldetector.drmd.client.input.DescentKeybinds.inputForward();
        var strafe = com.terminaldetector.drmd.client.input.DescentKeybinds.inputStrafe();
        var vertical = com.terminaldetector.drmd.client.input.DescentKeybinds.inputVertical();
        return Math.min(1f, (float) Math.sqrt(forward * forward + strafe * strafe + vertical * vertical));
    }

	/** Whole dashes affordable now, shared with the six lamps on the local Sol. */
	public static int dashReserve() {
		return Math.max(0, (int)(DescentClientState.energy / EnergySystem.DASH_COST));
	}

	private static int boostTier(MinecraftClient mc) {
		// A physical ship with an empty engine bay has no afterburner. Free flight has a stock grade.
		return mc.player.getVehicle() instanceof PyroShipEntity ship ? ship.getAfterburnerTier()
				: AfterburnerTiers.clamp(DescentClientState.afterburnerTier);
	}

	public static boolean boosting(MinecraftClient mc) {
		return DescentClientState.alwaysRun && boostTier(mc) > 0 && DescentClientState.energy > 0;
	}

	private static String speedLabel(float speed) {
		return speed >= 1000 ? String.format(Locale.ROOT,"%.1f km/s",speed / 1000)
				: String.format(Locale.ROOT,"%.1f m/s",speed);
	}

	private static int drawFlightStatus(DrawContext ctx, MinecraftClient mc, int x, int y, WorldLayer.Display layer) {
		panel(ctx, x, y, COLUMN, 37);
		int end = x + COLUMN - 5;
		line(ctx,mc,x+5,y+4,"SOL",colors.primary());
		line(ctx,mc,x+29,y+4,mc.options.getPerspective().isFirstPerson() ? "6DOF" : "CAM",colors.muted());
		right(ctx,mc,end,y+4,speedLabel(DescentClientState.speed),colors.text());
		line(ctx,mc,x+5,y+15,clip(mc, layer.title().getString().toUpperCase(Locale.ROOT), 74),colors.secondary());
		right(ctx,mc,end,y+15,DescentClientState.flightAssist ? Language.getInstance().get("hud.drmd.status.assist_on") : Language.getInstance().get("hud.drmd.status.assist_off"),
				DescentClientState.flightAssist ? colors.muted() : colors.primary());
		int tier = boostTier(mc);
		float thrust = commandedThrust();
		ctx.draw(() -> {
			for (int i = 0; i < 4; i++) {
				int xx = x + 5 + i * 3;
				ctx.fill(xx, y+32-i*2, xx+2, y+34, i < Math.round(thrust*4) ? colors.primary() : colors.track());
			}
		});
		right(ctx,mc,x+43,y+26,Math.round(100 * thrust) + "%",colors.text());
		line(ctx,mc,x+47,y+26,tier == 0 ? "AB–" : "AB" + tier,boosting(mc) ? colors.primary() : colors.muted());
		int reserve = dashReserve();
		String label = Text.translatable("hud.drmd.dash_reserve", reserve).getString();
		if (mc.textRenderer.getWidth(label) > 46) label = "×" + reserve;
		right(ctx,mc,end,y+26,label,reserve == 0 ? colors.alert() : colors.secondary());
		return y + 37;
	}

	private static void drawCoords(DrawContext ctx, MinecraftClient mc, int x, int y, AtmosphereColumn.Sample air) {
		var p = mc.player;
		panel(ctx, x, y, COLUMN, air == null ? 36 : 46);
		value(ctx, mc, x, y+4, "X", p.getX());
		value(ctx, mc, x, y+14, "Y", p.getY());
		value(ctx, mc, x, y+24, "Z", p.getZ());
		if (air != null) value(ctx, mc, x, y+34, Language.getInstance().get("hud.drmd.status.alt"), air.relativeHeight());
	}

	private static void value(DrawContext ctx, MinecraftClient mc, int x, int y, String name, double v) {
		line(ctx, mc, x+5, y, name, colors.secondary());
		right(ctx, mc, x+COLUMN-5, y, String.format(Locale.ROOT, "%.1f", v), colors.text());
	}

	private static int drawTargetPanel(DrawContext ctx, MinecraftClient mc, int x, int y, TargetInfo t) {
		boolean living = t.hpMax > 0;
		int h = living ? 28 : 16;
		panel(ctx, x, y, COLUMN, h);
		String distance = t.dist + " m";
		int end = x + COLUMN - 5;
		if (living) {
			drawTargetThumb(ctx, x+15, y+14, t);
			line(ctx, mc, x+31, y+4, clip(mc,Language.getInstance().get("hud.drmd.status." + t.type), COLUMN - 40),colors.primary());
			line(ctx, mc, x+31, y+16, String.format(Locale.ROOT,"%.1f m/s",t.vel),colors.text());
		} else {
			line(ctx, mc, x + 5, y + 4, clip(mc, t.name, COLUMN - 16 - mc.textRenderer.getWidth(distance)), colors.text());
		}
		right(ctx, mc, end, y+(living ? 16 : 4), distance, colors.secondary());
		return y + h;
	}

	/** Tiny procedural silhouette so the dossier reads at a glance without per-target art. */
	private static void drawTargetThumb(DrawContext ctx, int cx, int cy, TargetInfo t) {
		int c = colors.alert();
		switch (t.type) {
			case "STRUCTURE" -> {
				for (int i = 0; i < 9; i++) {
					ctx.fill(cx - i, cy + 8 - i * 2, cx + i + 1, cy + 9 - i * 2, i % 2 == 0 ? c : colors.dimAlert());
				}
			}
			case "DRONE" -> {
				ctx.fill(cx - 3, cy - 3, cx + 4, cy + 4, c);
				ctx.fill(cx - 9, cy - 1, cx - 4, cy + 2, colors.dimAlert());
				ctx.fill(cx + 5, cy - 1, cx + 10, cy + 2, colors.dimAlert());
			}
			case "PLAYER" -> {
				ctx.fill(cx - 2, cy - 8, cx + 3, cy - 3, c);
				ctx.fill(cx - 4, cy - 2, cx + 5, cy + 5, c);
				ctx.fill(cx - 2, cy + 6, cx + 3, cy + 10, colors.dimAlert());
			}
			default -> {
				ctx.fill(cx - 2, cy - 7, cx + 3, cy + 8, c);
				ctx.fill(cx - 7, cy - 2, cx + 8, cy + 2, colors.dimAlert());
			}
		}
	}

	private static void drawCombatLog(DrawContext ctx, MinecraftClient mc, int x, int y, int w, int h) {
		panel(ctx, x, y, w, h);
		int yy = y + 4;
		int rows = Math.max(1, (h - 6) / 10);
		for (var notice : LOG) {
			if (rows-- <= 0) break;
			line(ctx, mc, x + 4, yy, clip(mc, notice.message().getString(), w - 8), notice.critical() ? colors.alert() : colors.text());
			yy += 10;
		}
	}

	private static int drawEnvironment(DrawContext ctx, MinecraftClient mc, int x, int y, FlightEnvironment env) {
		int h = env.clearance().isEmpty() ? 27 : 38;
		panel(ctx, x, y, COLUMN, h);
		long time = Math.floorMod(mc.world.getTimeOfDay()+6000, 24000);
		String clock = String.format(Locale.ROOT,"%02d:%02d",time/1000, time%1000*60/1000);
		line(ctx,mc,x+5,y+4,clip(mc,env.location(),COLUMN-16-mc.textRenderer.getWidth(clock)),colors.text());
		right(ctx,mc,x+COLUMN-5,y+4,clock,colors.muted());
		line(ctx,mc,x+5,y+15,clip(mc,env.conditions(),COLUMN-10),colors.secondary());
		if (!env.clearance().isEmpty())
			line(ctx,mc,x+5,y+26,clip(mc,env.clearance(),COLUMN-10),env.urgent() ? colors.alert() : colors.text());
		return y+h;
	}

	// =============================================================== minimap

	private static final int MAP_CELLS = 36;
	private static final int MAP_STEP = 3;
	private static final int MAP_H = MAP_CELLS * 2 + 8;
	/** North-up height/color cache — rotated on blit by live ship yaw (no full rescan per turn). */
	private static final int[] mapColors = new int[MAP_CELLS * MAP_CELLS];
	private static final int[] mapHeights = new int[MAP_CELLS * MAP_CELLS];
	private static final boolean[] mapReady = new boolean[MAP_CELLS * MAP_CELLS];
	private static int mapCursor;
	private static boolean surfaceVisible;
	private static double mapOx, mapOz;
	private static boolean mapAnchored;
	private static long lastMapTick = Long.MIN_VALUE;
	private static final int MAP_BUDGET = 48; // heightmap samples per game tick

	private static void drawMinimap(DrawContext ctx, MinecraftClient mc, int x, int y, List<Entity> contacts) {
		int size = MAP_CELLS * 2;

		int ox = x + 4, oy = y + 4;
		boolean local = TerrainMap3d.usesLocalSections(mc);
		var sections = local ? TerrainMap3d.sections(mc) : null;
		if (local) mapAnchored = false;
		else pumpMapScan(mc);
		if (local ? !sections.hasTerrain(LocalTerrainSections.Plane.XZ) : !surfaceVisible) return;
		panel(ctx, x, y, size + 8, size + 8);
		float yaw = DescentClientState.attitudeValid
				? ShipAttitudeClient.get().yawDegrees()
				: mc.player.getYaw();
		float yawRad = yaw * ((float) Math.PI / 180f);
		double sin = Math.sin(yawRad), cos = Math.cos(yawRad);
		int half = MAP_CELLS / 2;
		double span = local ? (LocalTerrainSections.SIDE / 2) * LocalTerrainSections.STEP : MAP_CELLS * MAP_STEP / 2.0;
		double step = local ? span / half : MAP_STEP;
		double py = mc.player.getY();

		ctx.draw(() -> {
			// Ship-up blit from the north-up cache — turning only rotates the view, not the sampler.
			for (int gz = 0; gz < MAP_CELLS; gz++) {
				int color = 0, first = 0;
				for (int gx = 0; gx < MAP_CELLS; gx++) {
					double lx = (gx - half) * step;
					double lz = -(gz - half) * step;
					double wx = mc.player.getX() + lx * cos + lz * sin;
					double wz = mc.player.getZ() - lx * sin + lz * cos;
					int col = local ? sections.color(LocalTerrainSections.Plane.XZ, MathHelper.floor(wx),
							mc.player.getBlockY(), MathHelper.floor(wz)) : sampleMapColor(wx, wz, py);
					if (col == color) continue;
					if (color != 0)
						ctx.fill(ox + first * 2, oy + gz * 2, ox + gx * 2, oy + gz * 2 + 2, color);
					color = col;
					first = gx;
				}
				if (color != 0)
					ctx.fill(ox + first * 2, oy + gz * 2, ox + size, oy + gz * 2 + 2, color);
			}
			// Contacts in live ship frame.
			for (Entity e : contacts) {
				double dx = e.getX() - mc.player.getX();
				double dz = e.getZ() - mc.player.getZ();
				double lx = dx * cos - dz * sin;
				double lz = dx * sin + dz * cos;
				if (Math.abs(lx) > span || Math.abs(lz) > span) continue;
				int px = ox + (int) ((lx + span) / (span * 2) * size);
				int pz = oy + (int) ((-lz + span) / (span * 2) * size);
				ctx.fill(px - 1, pz - 1, px + 2, pz + 2, hostile(e) ? colors.alert() : colors.secondary());
			}
			// Own ship always centred — terrain slides under the marker as the cache reanchors.
			int mx = ox + size / 2;
			int my = oy + size / 2;
			ctx.fill(mx - 1, my - 2, mx + 2, my + 3, colors.text());
			ctx.fill(mx, my - 4, mx + 1, my - 1, colors.text());
			// Heading notch.
			ctx.fill(mx, my - 6, mx + 1, my - 4, colors.primary());
		});
	}

	/**
	 * Budgeted north-up terrain fill. Reanchors when the pilot leaves the cache centre; slows
	 * sampling during hard barrel rolls so the cockpit stays smooth.
	 */
	private static void pumpMapScan(MinecraftClient mc) {
		long now = mc.world.getTime();
		if (mapAnchored && lastMapTick == now) return;
		lastMapTick = now;
		double px = mc.player.getX();
		double pz = mc.player.getZ();
		if (!mapAnchored) {
			mapOx = px;
			mapOz = pz;
			mapAnchored = true;
			mapCursor = 0;
			java.util.Arrays.fill(mapReady, false);
		} else {
			double dx = px - mapOx;
			double dz = pz - mapOz;
			if (dx * dx + dz * dz > (MAP_STEP * 2.5) * (MAP_STEP * 2.5)) {
				// Move by whole samples. The overlap still describes exactly the same world cells.
				int cellsX = (int) Math.round(dx / MAP_STEP), cellsZ = (int) Math.round(dz / MAP_STEP);
				if (Math.abs((long) cellsX) >= MAP_CELLS || Math.abs((long) cellsZ) >= MAP_CELLS) {
					mapOx = px;
					mapOz = pz;
					mapCursor = 0;
					java.util.Arrays.fill(mapReady, false);
				} else {
					mapOx += cellsX * MAP_STEP;
					mapOz += cellsZ * MAP_STEP;
					shiftMap(cellsX, cellsZ);
				}
			}
		}
		int budget = MAP_BUDGET;
		if (Math.abs(ShipAttitudeClient.rollSpeed()) > 90f) budget = 12;
		BlockPos.Mutable probe = new BlockPos.Mutable();
		int half = MAP_CELLS / 2;
		int total = MAP_CELLS * MAP_CELLS;
		int previousX = Integer.MIN_VALUE, previousY = 0, previousZ = 0;
		net.minecraft.world.chunk.WorldChunk column = null;
		for (int n = 0; n < budget; n++) {
			int idx = mapCursor;
			if (++mapCursor == total) mapCursor = 0;
			int gx = idx % MAP_CELLS;
			int gz = idx / MAP_CELLS;
			int bx = MathHelper.floor(mapOx + (gx - half) * MAP_STEP);
			int bz = MathHelper.floor(mapOz + (gz - half) * MAP_STEP);
			int color = 0, top = mc.world.getBottomY();
			if (mc.world.isChunkLoaded(bx >> 4, bz >> 4)) {
				top = mc.world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz);
				if (top > mc.world.getBottomY()) {
					// Never carry the result over a tick or a section boundary.
					int cx = bx >> 4, cy = (top - 1) >> 4, cz = bz >> 4;
					if (cx != previousX || cy != previousY || cz != previousZ) {
						previousX = cx;
						previousY = cy;
						previousZ = cz;
						column = CubicAvailability.fullColumnAt(mc.world, new D6ChunkPos(cx, cy, cz));
					}
					if (column != null) {
						probe.set(bx, top-1, bz);
						var state = column.getBlockState(probe);
						if (!state.isAir()) color = state.getMapColor(mc.world, probe).color;
					}
				}
			}
			// Outside the local cube window, reuse measured terrain only. Never
			// generate substitute terrain or synchronously request another column.
			if (color == 0 && mc.world.getRegistryKey() == net.minecraft.world.World.OVERWORLD) {
				color = PlanetClientState.INSTANCE.observedColour(bx,bz,0);
				if (color != 0) top = Math.round(PlanetClientState.INSTANCE.observedSurfaceY(bx,bz,0));
			}
			mapHeights[idx] = top;
			mapReady[idx] = color != 0;
			mapColors[idx] = color == 0 ? 0 : 0xff000000 | color;
		}
		surfaceVisible = false;
		for (boolean present : mapReady) {
			if (present) { surfaceVisible = true; break; }
		}
	}

	/** Shift in place and discard the edges crossing a row or the sampled rectangle. */
	private static void shiftMap(int dx, int dz) {
		int n = MAP_CELLS;
		int shift = dz * n + dx;
		int from = Math.max(shift, 0), to = Math.max(-shift, 0), count = mapReady.length - Math.abs(shift);
		System.arraycopy(mapReady, from, mapReady, to, count);
		System.arraycopy(mapHeights, from, mapHeights, to, count);
		System.arraycopy(mapColors, from, mapColors, to, count);
		for (int row = 0; row < n; row++) {
			int start = row * n;
			if (row + dz < 0 || row + dz >= n)
				java.util.Arrays.fill(mapReady, start, start + n, false);
			else if (dx > 0) java.util.Arrays.fill(mapReady, start + n - dx, start + n, false);
			else if (dx < 0) java.util.Arrays.fill(mapReady, start, start - dx, false);
		}
	}

	/** Bilinear-ish nearest cell from the north-up cache, height-shaded vs pilot altitude. */
	private static int sampleMapColor(double wx, double wz, double playerY) {
		int half = MAP_CELLS / 2;
		double fx = (wx - mapOx) / MAP_STEP + half;
		double fz = (wz - mapOz) / MAP_STEP + half;
		int gx = MathHelper.floor(fx);
		int gz = MathHelper.floor(fz);
		if (gx < 0 || gz < 0 || gx >= MAP_CELLS || gz >= MAP_CELLS) return 0;
		int idx = gz * MAP_CELLS + gx;
		if (!mapReady[idx]) return 0x66061018;
		int base = mapColors[idx];
		if (base == 0) return 0;
		double delta = MathHelper.clamp((mapHeights[idx] - playerY) / 48.0, -1.0, 1.0);
		int rgb = base & 0xFFFFFF;
		return 0xFF000000 | shade(rgb, (float) (0.70 + delta * 0.30));
	}

	private static int shade(int rgb, float k) {
		int r = MathHelper.clamp((int) (((rgb >> 16) & 0xFF) * k), 0, 255);
		int g = MathHelper.clamp((int) (((rgb >> 8) & 0xFF) * k), 0, 255);
		int b = MathHelper.clamp((int) ((rgb & 0xFF) * k), 0, 255);
		return (r << 16) | (g << 8) | b;
	}

	// =============================================================== right column

	private static int drawRadar(DrawContext ctx, MinecraftClient mc, int x, int y, int size, List<Entity> contacts) {
		int h = size + 20;
		panel(ctx, x, y, size + 8, h);
		int ox = x + 4 + size / 2;
		int oy = y + 14 + size / 2;
		int r = size / 2 - 4;

		ctx.draw(() -> {
			ring(ctx, ox, oy, r, colors.muted());
			ring(ctx, ox, oy, r * 2 / 3, colors.muted());
			ring(ctx, ox, oy, r / 3, colors.muted());
			ctx.fill(ox - r, oy, ox + r + 1, oy + 1, colors.muted());
			ctx.fill(ox, oy - r, ox + 1, oy + r + 1, colors.muted());

		});
		var tr = mc.textRenderer;
		ctx.drawText(tr, Text.literal("+Y"), ox - 5, y + 4, colors.text(), false);
		ctx.drawText(tr, Text.literal("-Y"), ox - 5, oy + r + 1, colors.text(), false);
		ctx.drawText(tr, Text.literal("-X"), x + 1, oy - 4, colors.text(), false);
		ctx.drawText(tr, Text.literal("+X"), x + size + 7 - tr.getWidth("+X"), oy - 4, colors.text(), false);

		if (!DescentClientState.radar) {
			Text off = Text.translatable("drmd.options.off");
			ctx.drawText(tr, off, ox - tr.getWidth(off) / 2, oy - 4, colors.primary(), false);
			return y + h;
		}

		// Project into the ship frame so the scope stays true through loops and barrel rolls.
		ShipAttitude att = DescentClientState.attitudeValid ? ShipAttitudeClient.get() : null;
		Vec3d fwd = att != null ? att.forward() : mc.player.getRotationVec(1f);
		Vec3d up = att != null ? att.up() : new Vec3d(0, 1, 0);
		Vec3d right = fwd.crossProduct(up);
		if (right.lengthSquared() < 1e-8) right = new Vec3d(1, 0, 0);
		right = right.normalize();

		double range = radarRange();
		Vec3d eye = mc.player.getEyePos();
		for (Entity e : contacts) {
			Vec3d rel = e.getPos().subtract(eye);
			double dist = rel.length();
			if (dist > range || dist < 1e-3) continue;
			// Depth (forward) drives the blip size, lateral/vertical drive the position.
			double lx = rel.dotProduct(right) / range;
			double ly = rel.dotProduct(up) / range;
			double lf = rel.dotProduct(fwd) / range;
			int px = ox + (int) (lx * r);
			int py = oy - (int) (ly * r);
			if (px < ox - r || px > ox + r || py < oy - r || py > oy + r) continue;
			int col = hostile(e) ? colors.alert() : colors.secondary();
			int s = lf > 0 ? 2 : 1;
			ctx.fill(px - s / 2, py - s / 2, px - s / 2 + s + 1, py - s / 2 + s + 1, col);
		}
		ctx.fill(ox - 1, oy - 1, ox + 2, oy + 2, colors.text());
		return y + h;
	}

    private static String weaponLabel(String key) {
        return Language.getInstance().get("hud.drmd.armament." + key);
    }

    private static String armamentName(ItemStack stack){
        if(stack.isEmpty())return "—";
        if(stack.getItem() instanceof DescentWeaponItem weapon){
            var entry=ArsenalCatalog.get(weapon.getDef().id);
            return (entry == null ? weapon.getDef().displayName : entry.hudSlot()).getString();
        }
        if(stack.getItem() instanceof BombardmentItems.BombBayItem bomb&&bomb.programmable()){
            var program=bomb.program(stack);
            return (bomb.getOrdnance().heavyCluster ? weaponLabel("cluster_heavy_short") : weaponLabel("cluster_short"))
                    + " " + program.map(p -> weaponLabel("pattern." + p.pattern().name().toLowerCase(Locale.ROOT))).orElse("?");
        }
        return stack.getName().getString();
    }
    private static String armamentResource(ItemStack stack){
        if(stack.isEmpty())return "—";
        if(stack.getItem() instanceof DescentWeaponItem)return "E"+(int)MathHelper.clamp(DescentClientState.energy,0,999);
        return String.format(Locale.ROOT,"%02d",Math.min(99,stack.getCount()));
    }
    private static int activeBank(MinecraftClient mc){
        if(com.terminaldetector.drmd.inventory.DroneArsenal.hasRightWeapon(mc.player)
                && com.terminaldetector.drmd.client.input.DescentKeybinds.solRightWeapon.isPressed())return 3;
        if(com.terminaldetector.drmd.client.input.DescentKeybinds.auxiliary.isPressed())return 2;
        return mc.options.useKey.isPressed()?1:0;
    }
    private static ItemStack shownArmament(MinecraftClient mc){
        int bank=activeBank(mc);
        var stack=WeaponViewRenderer.displayedChannel(mc,bank);
        return stack.isEmpty() && bank<2 ? WeaponViewRenderer.displayedChannel(mc,bank+5) : stack;
    }
	private static String bindingLabel(MinecraftClient mc, net.minecraft.client.option.KeyBinding binding) {
		return switch (binding.getBoundKeyTranslationKey()) {
			case "key.mouse.left" -> Text.translatable("hud.drmd.key_left").getString();
			case "key.mouse.right" -> Text.translatable("hud.drmd.key_right").getString();
			case "key.mouse.middle" -> Text.translatable("hud.drmd.key_middle").getString();
            case "key.mouse.4" -> "MB4";
			default -> clip(mc, binding.getBoundKeyLocalizedText().getString(), 22);
		};
	}

    private static final int[] RACK_ORDER={0,5,1,6,2,3};
    private static int drawWeapons(DrawContext ctx, MinecraftClient mc, int x, int y, int w) {
        int active=activeBank(mc), count=0;
        var rows=new ItemStack[RACK_ORDER.length];
        int visible=0;
        for(int i=0;i<rows.length;i++){
            var stack=rows[i]=WeaponViewRenderer.displayedChannel(mc,RACK_ORDER[i]);
            if(stack.isEmpty())continue;
            int j=0;
            while(j<i && rows[j]!=stack)j++;
            if(j==i){visible|=1<<i;count++;}
        }
        updateReserves(mc);
        boolean first=rockets+mines>0,second=bombs+orbs>0;
        if(count==0&&!first&&!second)return y;
        int h=7+11*(count+(first?1:0)+(second?1:0));
        panel(ctx,x,y,w,h);
        int row=y+5;
        for(int i=0;i<rows.length;i++){
            if((visible&(1<<i))==0)continue;
            int socket=RACK_ORDER[i],bank=FlightRack.trigger(socket);
            var stack=rows[i];
            var binding=switch(bank){
                case 0 -> mc.options.attackKey;
                case 1 -> mc.options.useKey;
                case 2 -> DescentKeybinds.auxiliary;
                default -> DescentKeybinds.solRightWeapon;
            };
            String key=bindingLabel(mc,binding);
            if(bank<2 && (socket>=5 || (visible&(1<<(i+1)))!=0))key += " " + weaponLabel(socket >= 5 ? "right" : "left");
            else if(socket==0 && rows[0]==rows[2])key+="/"+bindingLabel(mc,mc.options.useKey);
            String resource=armamentResource(stack);
            int start=x+10+mc.textRenderer.getWidth(key);
            boolean highlighted=DroneCombatInput.held(mc,socket)||active==bank;
            int color=highlighted?colors.primary():colors.text();
            if(highlighted)ctx.fill(x,row,x+2,row+8,colors.primary());
            line(ctx,mc,x+5,row,key,colors.muted());
            line(ctx,mc,start,row,clip(mc,armamentName(stack),Math.max(8,x+w-start-10-mc.textRenderer.getWidth(resource))),color);
            right(ctx,mc,x+w-5,row,resource,color);
            row+=11;
        }
		if (first) {
			line(ctx,mc,x+5,row,weaponLabel("rockets") + " " + rockets, colors.muted());
			right(ctx,mc,x+w-5,row,bindingLabel(mc,DescentKeybinds.mine) + " " + weaponLabel("mines") + " " + mines, colors.muted());
			row += 11;
		}
		if (second) {
			line(ctx,mc,x+5,row,weaponLabel("bombs") + " " + bombs, colors.muted());
			right(ctx,mc,x+w-5,row,weaponLabel("orbs") + " " + orbs, colors.muted());
		}
		return y+h;
	}

	private static int drawDefense(DrawContext ctx, MinecraftClient mc, int x, int y, int w) {
		panel(ctx, x, y, w, 37);
		meter(ctx, mc, x, y+4, Language.getInstance().get("hud.drmd.status.shield"), DescentClientState.shield / Math.max(1f, DescentClientState.shieldMax), colors.secondary());
		meter(ctx, mc, x, y+15, Language.getInstance().get("hud.drmd.status.energy"), DescentClientState.energy / Math.max(1f, DescentClientState.energyMax), colors.primary());
		meter(ctx, mc, x, y+26, Language.getInstance().get("hud.drmd.status.hp"), mc.player.getHealth() / Math.max(1f, mc.player.getMaxHealth()), colors.text());
		return y+37;
	}

	private static void meter(DrawContext ctx, MinecraftClient mc, int x, int y, String name, float value, int color) {
		int tint = value < .25f ? colors.alert() : color;
		line(ctx, mc, x+5, y, name, colors.muted());
		segBar(ctx, x+30, y+2, 54, 4, value, tint);
		right(ctx, mc, x+COLUMN-5, y, Math.round(value*100)+"%", tint);
	}

	/** Card for whatever is in hand: real ordnance or weapon stats, never invented numbers. */
	private static void drawOrdnanceCard(DrawContext ctx, MinecraftClient mc, int x, int y, int w) {
		int h = 58;
		ItemStack held = shownArmament(mc);
		panel(ctx, x, y, w, h);
		if (held.getItem() instanceof BombardmentItems.BombBayItem bomb) {
			OrdnanceType o = bomb.getOrdnance();
			line(ctx, mc, x + 4, y + 4, weaponLabel("bomb"), colors.primary());
			String payload = o.payload == OrdnanceType.SubmunitionPayload.VIRUS_NETHER ? "virus_nether"
					: o.payload == OrdnanceType.SubmunitionPayload.VIRUS_SCULK ? "virus_sculk"
					: o.payload == OrdnanceType.SubmunitionPayload.LASER ? "cluster_laser"
					: o.heavyCluster ? "cluster_heavy"
					: o.cluster ? "cluster"
					: o.rocket ? "rocket"
					: o.incendiary ? "incendiary" : "area";
			line(ctx, mc, x + 4, y + 15, clip(mc, weaponLabel(payload), w - 8), colors.text());
			String program = bomb.programmable()
					? bomb.program(held).map(p -> weaponLabel("pattern." + p.pattern().name().toLowerCase(Locale.ROOT)) + " / " + p.stages())
							.orElseGet(() -> weaponLabel("no_program"))
					: weaponLabel(o.blastPower >= 1.2f ? "blast_high" : o.blastPower >= 0.8f ? "blast_medium" : "blast_low");
			line(ctx, mc, x + 4, y + 26, clip(mc, program, w - 8), colors.text());
			line(ctx, mc, x + 4, y + 36, I18n.translate("hud.drmd.armament.radius", Math.round(o.blastPower * 8f)), colors.text());
			line(ctx, mc, x + 4, y + 46, I18n.translate("hud.drmd.armament.count", String.format(Locale.ROOT, "%02d", held.getCount())), colors.text());
			ctx.drawItem(held, x + w - 20, y + h - 22);
		} else if (held.getItem() instanceof DescentWeaponItem weapon) {
			var def = weapon.getDef();
			line(ctx, mc, x + 4, y + 4, clip(mc, def.displayName.getString().toUpperCase(Locale.ROOT), w - 8), colors.primary());
			line(ctx, mc, x + 4, y + 15, clip(mc,weaponLabel("category." + def.category) + " · " + weaponLabel("damage." + def.dmgClass.id),w-8), colors.text());
			line(ctx, mc, x + 4, y + 26, I18n.translate("hud.drmd.armament.damage", Math.round(def.damage)), colors.text());
			line(ctx, mc, x + 4, y + 36, I18n.translate("hud.drmd.armament.radius", Math.round(com.terminaldetector.drmd.weapon.core.WeaponCore.radiusBlocks(def.splashRadius))), colors.text());
			float cost = com.terminaldetector.drmd.energy.ModuleEnergy.module(held).burst();
			line(ctx, mc, x + 4, y + 46, I18n.translate("hud.drmd.armament.energy", String.format(Locale.ROOT, "%.1f", cost)),
					cost > DescentClientState.energy ? colors.alert() : colors.text());
			ctx.drawItem(held, x + w - 20, y + h - 22);
		}
	}

	// =============================================================== centre

	private static void drawTargetBar(DrawContext ctx, MinecraftClient mc, int cx, int y, int w, TargetInfo t) {
		int x = cx - w / 2;
		panel(ctx, x, y, w, 24);
		ctx.drawCenteredTextWithShadow(mc.textRenderer, Text.literal(clip(mc, t.name.toUpperCase(Locale.ROOT), w - 8)),
				cx, y + 3, colors.text());
		float pct = MathHelper.clamp(t.hp / (float) t.hpMax, 0f, 1f);
		int bx = x + 5, by = y + 14, bw = w - 10, bh = 6;
		ctx.fill(bx, by, bx + bw, by + bh, colors.track());
		ctx.fill(bx, by, bx + (int) (bw * pct), by + bh, pct < 0.34f ? colors.alert() : colors.dimAlert());
		String hp = t.hp + "/" + t.hpMax;
		ctx.drawText(mc.textRenderer, Text.literal(hp), cx - mc.textRenderer.getWidth(hp) / 2, by - 1, colors.text(), true);
	}

	private static void drawReticle(DrawContext ctx, int cx, int cy, TargetInfo t) {
		boolean lock = t != null && t.hpMax > 0;
		int c = lock ? colors.alert() : colors.primary();
		// Keep the vanilla centre pixel and its attack cooldown unobstructed.
		ctx.draw(() -> {
			for (int s = -1; s <= 1; s += 2) {
				int x = cx + s*12;
				ctx.fill(x-3,cy+1,x+4,cy+2,0x9908151d);
				ctx.fill(x-3,cy,x+4,cy+1,c);
				lineTo(ctx, x, cy-1, x-s*2, cy-5, c);
				lineTo(ctx, x, cy+1, x-s*2, cy+5, c);
			}
			ctx.fill(cx-2,cy-11,cx+3,cy-10,c);
			if (lock) ring(ctx, cx, cy, 18, FlightPalette.alpha(colors.alert(), 0xca));
		});
	}

	private static void drawAttitudeLadder(DrawContext ctx, int cx, int cy) {
		if (!DescentClientState.attitudeValid) return;
		double a = Math.toRadians(DescentCamera.hudRoll());
		double cos = Math.cos(a), sin = Math.sin(a);
		double pitch = MathHelper.clamp(DescentClientState.pitch * .35f, -22, 22);
		int x = cx - (int)Math.round(pitch*sin), y = cy + (int)Math.round(pitch*cos);
		ctx.draw(() -> {
			for (int side = -1; side <= 1; side += 2) {
				int u = x + (int)Math.round(34*side*cos), v = y + (int)Math.round(34*side*sin);
				lineTo(ctx, u, v, x+(int)Math.round(49*side*cos), y+(int)Math.round(49*side*sin), FlightPalette.alpha(colors.secondary(), 0xd8));
				lineTo(ctx, u, v, u+(int)Math.round(3*sin), v-(int)Math.round(3*cos), colors.secondary());
			}
		});
	}

	// =============================================================== targeting

	private static List<Entity> contactCache = List.of();
	private static long contactStamp = Long.MIN_VALUE;

	/** Radar + minimap share one sweep, refreshed on a tick budget rather than per frame. */
	public static double radarRange() { return 96 * (1 - .7 * DescentClientState.smokeObscurity); }

	public static List<Entity> scanContacts(MinecraftClient mc) {
		bind(mc);
		long now = mc.world.getTime();
		if (contactStamp != Long.MIN_VALUE && now >= contactStamp && now - contactStamp < 4) return contactCache;
		contactStamp = now;
		// Stop in the section query, before an unbounded list of drops, projectiles
		// and other contacts could be materialised on the render thread.
		var out = new ArrayList<LivingEntity>();
		mc.world.collectEntitiesByType(net.minecraft.util.TypeFilter.instanceOf(LivingEntity.class),
				mc.player.getBoundingBox().expand(96),
				e -> e != mc.player && e.isAlive() && !e.isSpectator(), out, 128);
		contactCache = List.copyOf(out);
		return contactCache;
	}

	public static boolean hostile(Entity e) {
		// DroneEntity extends HostileEntity, so the whole DRMD roster is covered here.
		return e instanceof net.minecraft.entity.mob.HostileEntity;
	}

	private static TargetInfo targetCache;
	private static long targetStamp = Long.MIN_VALUE;

	private static TargetInfo resolveTarget(MinecraftClient mc) {
		long now = mc.world.getTime();
		// One raycast + entity sweep per game tick is enough; HUD may paint at 120+ fps.
		if (targetStamp == now) return targetCache;
		targetStamp = now;

		Vec3d eye = mc.player.getEyePos();
		Vec3d dir = DescentClientState.attitudeValid
				? ShipAttitudeClient.get().forward()
				: mc.player.getRotationVec(1f);
		Vec3d end = com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedEnd(mc.world, eye, eye.add(dir.multiply(160)));

		BlockHitResult blockHit = mc.world.raycast(new RaycastContext(eye, end,
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
		double blockDist = blockHit.getType() == HitResult.Type.BLOCK ? eye.distanceTo(blockHit.getPos()) : eye.distanceTo(end);

		EntityHitResult hit = rayEntity(mc, eye, end, Math.min(blockDist + 0.5, eye.distanceTo(end)));
		if (hit != null && hit.getEntity() instanceof LivingEntity living) {
			String name = living.getName().getString();
			if (living.getId() != lastTargetId) {
				lastTargetId = living.getId();
				pushNotice(Text.translatable("hud.drmd.target_locked", living.getName()), false);
			}
			targetCache = new TargetInfo(
					name,
					entityType(living),
					(int) living.getHealth(),
					(int) living.getMaxHealth(),
					(int) mc.player.distanceTo(living),
					(float) living.getVelocity().length() * 20f);
			return targetCache;
		}
		lastTargetId = -1;
		if (blockHit.getType() == HitResult.Type.BLOCK) {
			BlockPos pos = blockHit.getBlockPos();
			var state = mc.world.getBlockState(pos);
			targetCache = new TargetInfo(
					state.getBlock().getName().getString(),
					"STRUCTURE",
					0, 0,
					(int) blockDist,
					0f);
			return targetCache;
		}
		targetCache = null;
		return null;
	}

	private static String entityType(LivingEntity e) {
		if (e instanceof com.terminaldetector.drmd.entity.DroneEntity) return "DRONE";
		if (e instanceof net.minecraft.entity.player.PlayerEntity) return "PLAYER";
		if (e instanceof net.minecraft.entity.mob.HostileEntity) return "HOSTILE";
		return "CONTACT";
	}

	private static EntityHitResult rayEntity(MinecraftClient mc, Vec3d eye, Vec3d end, double maxDist) {
		Entity focused = null;
		double best = maxDist;
		// A nearby wall bounds the aim query too. Keep every living candidate
		// along the visible ray so entity order cannot change the nearest hit.
		Vec3d delta = end.subtract(eye);
		if (delta.lengthSquared() > maxDist * maxDist) delta = delta.normalize().multiply(maxDist);
		var volume = mc.player.getBoundingBox().stretch(delta).expand(2);
		for (Entity e : mc.world.getEntitiesByClass(LivingEntity.class, volume,
				candidate -> candidate != mc.player && candidate.isAlive() && !candidate.isSpectator())) {
			var opt = e.getBoundingBox().expand(0.3).raycast(eye, end);
			if (opt.isPresent()) {
				double d = eye.distanceTo(opt.get());
				if (d < best) {
					best = d;
					focused = e;
				}
			}
		}
		return focused == null ? null : new EntityHitResult(focused);
	}

	private static void maybeCombatLog(MinecraftClient mc) {
		float shield = DescentClientState.shield;
		boolean critical = shield > 0 && shield < (shieldCritical ? 35 : 30);
		boolean engaged = boosting(mc);
		if (critical && !shieldCritical) pushNotice(Text.translatable("hud.drmd.shield_critical"), true);
		if (engaged && !afterburnerEngaged) pushNotice(Text.translatable("hud.drmd.afterburner_engaged"), false);
		shieldCritical = critical;
		afterburnerEngaged = engaged;
	}

	// =============================================================== ammo counting

	// Missile counting goes through ArsenalCatalog.hudMissileOrder(). There was a second, private
	// copy of that list here; it had already drifted (no heavy rocket) and nothing called it.
	private static Item[] bombItems;

	private static Item[] bombItems() {
		if (bombItems == null) {
			bombItems = new Item[]{ModItems.BOMB_TNT, ModItems.BOMB_CLUSTER,
					ModItems.BOMB_HEAVY_CLUSTER, ModItems.BOMB_CLUSTER_VIRUS_NETHER,
					ModItems.BOMB_CLUSTER_VIRUS_SCULK, ModItems.BOMB_CLUSTER_LASER,
					ModItems.BOMB_ROCKET, ModItems.BOMB_INCENDIARY, ModItems.BOMB_GUIDED};
		}
		return bombItems;
	}

	private static Item lastShown;
	private static long lastSelection;
	private static long reserveTick = Long.MIN_VALUE;
	private static int rockets, mines, bombs, orbs;

	// Hand and loadout can alias the same stack. Count each once and share the
	// snapshot across all frames of a game tick.
	private static void updateReserves(MinecraftClient mc) {
		long now = mc.world.getTime();
		if (reserveTick == now) return;
		reserveTick = now;
		rockets = mines = bombs = orbs = 0;
		var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ItemStack,Boolean>());
		var missiles = ArsenalCatalog.hudMissileOrder();
		var mineTypes = ArsenalCatalog.hudMineOrder();
		for (var inventory : List.of(mc.player.getInventory(), com.terminaldetector.drmd.inventory.DroneLoadout.of(mc.player))) {
			for (int i = 0; i < inventory.size(); i++) {
				var stack = inventory.getStack(i);
				if (stack.isEmpty() || !seen.add(stack)) continue;
				if (stack.isOf(ModItems.SHIELD_ORB)) orbs += stack.getCount();
				if (contains(stack, missiles)) rockets += stack.getCount();
				if (contains(stack, mineTypes)) mines += stack.getCount();
				if (contains(stack, bombItems())) bombs += stack.getCount();
			}
		}
	}

	private static boolean contains(ItemStack stack, Item[] types) {
		for (var type : types) if (type != null && stack.isOf(type)) return true;
		return false;
	}

	// =============================================================== primitives

	// DrawContext.fill ordinarily flushes the immediate provider after each
	// rectangle. Batch consecutive GUI quads only. Text and item renderers
	// stay outside these scopes so that their layer/depth ordering is unchanged.

	private static void panel(DrawContext ctx, int x, int y, int w, int h) {
		ctx.draw(() -> {
			ctx.fill(x, y+2, x+w, y+h-2, colors.background());
			ctx.fill(x+2, y, x+w-2, y+2, colors.background());
			ctx.fill(x+2, y+h-2, x+w-2, y+h, colors.background());
			ctx.fill(x+2, y, x+w-2, y+1, FlightPalette.alpha(colors.secondary(), 0x44));
			ctx.fill(x+2, y, x+Math.min(18,w/3), y+1, colors.primary());
		});
	}

	private static void right(DrawContext ctx, MinecraftClient mc, int right, int y, String s, int color) {
		line(ctx, mc, right - mc.textRenderer.getWidth(s), y, s, color);
	}

	private static void line(DrawContext ctx, MinecraftClient mc, int x, int y, String s, int color) {
		ctx.drawText(mc.textRenderer, Text.literal(s), x, y, color, false);
	}

	private static String clip(MinecraftClient mc, String s, int maxWidth) {
		if (mc.textRenderer.getWidth(s) <= maxWidth) return s;
		int textWidth = maxWidth - mc.textRenderer.getWidth("…");
		return textWidth > 0 ? mc.textRenderer.trimToWidth(s, textWidth) + "…" : "";
	}

	private static void segBar(DrawContext ctx, int x, int y, int w, int h, float pct, int color) {
		int segs = w < 36 ? 8 : 12;
		int filled = Math.round(segs * MathHelper.clamp(pct, 0f, 1f));
		for (int i = 0; i < segs; i++) {
			int start = x + i * (w+1) / segs;
			int end = x + (i+1) * (w+1) / segs - 1;
			ctx.fill(start,y,end,y+h,i < filled ? color : colors.track());
		}
	}

	private static void ring(DrawContext ctx, int cx, int cy, int r, int color) {
		HudRaster.ring(ctx::fill, cx, cy, r, color);
	}

	/** Bresenham segment — the GUI layer only gives axis-aligned rectangles. */
	private static void lineTo(DrawContext ctx, int x0, int y0, int x1, int y1, int color) {
		int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
		int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
		int err = dx + dy;
		int guard = 0;
		while (guard++ < 512) {
			ctx.fill(x0, y0, x0 + 1, y0 + 1, color);
			if (x0 == x1 && y0 == y1) break;
			int e2 = 2 * err;
			if (e2 >= dy) { err += dy; x0 += sx; }
			if (e2 <= dx) { err += dx; y0 += sy; }
		}
	}

	private static PendingImpactMap lastImpacts;
	private static long lastImpactTick, nearestImpact = PendingImpactMap.NONE;

	/** Column / End / orbit aftermath cue — visible even outside 6DoF. */
	private static boolean renderReactorSyncStrip(DrawContext ctx, MinecraftClient mc, int sw) {
		var sync = com.terminaldetector.drmd.client.sync.ClientReactorSync.INSTANCE;
		int breachSec = sync.nearestBreachSeconds(
				mc.player.getX(), mc.player.getY(), mc.player.getZ());
		int falls = sync.falls().size();
		boolean campaign = DescentClientState.worldFate.startsWith("CAMPAIGN_");
		boolean fateActive = campaign || DescentClientState.isSilenceEnding() || DescentClientState.isVoidEnding();
		boolean orbital = mc.world.getRegistryKey() == net.minecraft.world.World.END
				|| mc.world.getRegistryKey() == net.minecraft.world.World.OVERWORLD
				&& mc.player.getY() >= com.terminaldetector.drmd.world.level.WorldLevels.SKY_TOP;
		var impacts = orbital ? PlanetClientState.INSTANCE.pendingImpacts() : PendingImpactMap.EMPTY;
		if (lastImpacts != impacts || lastImpactTick != mc.world.getTime()) {
			lastImpactTick = mc.world.getTime();
			lastImpacts = impacts;
			nearestImpact = impacts.nearest(mc.player.getX(), mc.player.getZ());
		}
		long age = mc.world.getTime() - sync.lastGameTime();
		boolean recent = sync.lastGameTime() >= 0 && age >= 0 && age < 160;
		if (!fateActive && breachSec < 0 && falls <= 0 && !recent
				&& nearestImpact == PendingImpactMap.NONE) return false;

		String line;
		int color;
		if (campaign) {
			line = Text.translatable("message.drmd.campaign." +
					DescentClientState.worldFate.substring(9).toLowerCase(java.util.Locale.ROOT)).getString();
			color = colors.primary();
		} else if (DescentClientState.isVoidEnding()) {
			line = I18n.translate("hud.drmd.status.void");
			color = 0xFFAA66FF;
		} else if ("SILENCE".equals(DescentClientState.worldFate)) {
			line = I18n.translate("hud.drmd.status.silence", DescentClientState.fateDecayTicks);
			color = colors.muted();
		} else if (breachSec >= 0) {
			line = I18n.translate("hud.drmd.status.breach", breachSec);
			color = breachSec <= 15 ? colors.alert() : colors.primary();
		} else if (falls > 0) {
			line = I18n.translate("hud.drmd.status.meteors", falls);
			color = colors.primary();
		} else if (nearestImpact != PendingImpactMap.NONE) {
			line = Text.translatable("hud.drmd.pending_impact", (int)(nearestImpact >> 32), (int)nearestImpact).getString();
			if (mc.textRenderer.getWidth(line) > sw - 8)
				line = Text.translatable("hud.drmd.pending_impact_short").getString();
			color = colors.primary();
		} else {
			line = I18n.translate(sync.lastOrbital() ? "hud.drmd.status.orbital" : "hud.drmd.status.facility");
			color = colors.muted();
		}
		line = clip(mc, line, sw - 12);
		int tw = mc.textRenderer.getWidth(line);
		int x = (sw - tw) / 2;
		int y = 6;
		ctx.fill(x - 4, y - 2, x + tw + 4, y + 11, colors.background());
		ctx.drawText(mc.textRenderer, Text.literal(line), x, y, color, false);
		return true;
	}

	private record TargetInfo(String name, String type, int hp, int hpMax, int dist, float vel) {}
}
