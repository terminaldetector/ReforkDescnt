package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.gen.densityfunction.DensityFunction;

import java.util.Optional;

/**
 * Seeded terrain for the native cubic Continuum noise router.
 * Noise is sampled in world XYZ. BCC handles loading, filling and saving each cube.
 */
public record ContinuumTerrain(DensityFunction ground, DensityFunction gallery,
                               DensityFunction crosscut, DensityFunction fault,
                               Optional<DensityFunction> lunarRoughness, boolean cubicMoon, Optional<PlanetScale> scale)
		implements DensityFunction.Base {
	public static final int BOTTOM_Y = -16_384;
	public static final int TOP_Y = 16_384;
	public static final int SURFACE_LIMIT_Y = 320;
	public static final int SHAFT_X = 256;
	public static final int SHAFT_Z = 0;
	public static final int SHAFT_BOTTOM_Y = -4_096;

	private static final int CRUST_BLEND_BOTTOM = -128;
	private static final int CRUST_BLEND_TOP = -64;
	private static final int SPAWN_CENTER = 8;
	private static final int SPAWN_LANDING_RADIUS = 52;
	private static final double SPAWN_LANDING_CREST_Y = 68.5;
	private static final int FAULT_BOTTOM = -6_400;
	private static final int FAULT_TOP = -72;
	private static final double SHAFT_RADIUS = 12;
	private static final double SHAFT_WALL_SCALE = 6;
	private static final Asteroid[] ORBITAL_ASTEROIDS = {
			new Asteroid(112, 2_112, -46, 26, 19, 30),
			new Asteroid(-132, 2_184, 92, 48, 34, 39),
			new Asteroid(64, 2_408, 176, 34, 28, 42),
			new Asteroid(480, 2_776, -221, 78, 48, 60),
			new Asteroid(-401, 3_228, -270, 56, 32, 54)
	};

	public ContinuumTerrain(DensityFunction ground, DensityFunction gallery, DensityFunction crosscut,
			DensityFunction fault, Optional<DensityFunction> lunarRoughness, boolean cubicMoon) {
		this(ground, gallery, crosscut, fault, lunarRoughness, cubicMoon, Optional.empty());
	}

	private static final MapCodec<ContinuumTerrain> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			DensityFunction.FUNCTION_CODEC.fieldOf("ground").forGetter(ContinuumTerrain::ground),
			DensityFunction.FUNCTION_CODEC.fieldOf("gallery").forGetter(ContinuumTerrain::gallery),
			DensityFunction.FUNCTION_CODEC.fieldOf("crosscut").forGetter(ContinuumTerrain::crosscut),
			DensityFunction.FUNCTION_CODEC.fieldOf("fault").forGetter(ContinuumTerrain::fault),
			DensityFunction.FUNCTION_CODEC.optionalFieldOf("lunar_roughness").forGetter(ContinuumTerrain::lunarRoughness),
			Codec.BOOL.optionalFieldOf("cubic_moon", false).forGetter(ContinuumTerrain::cubicMoon),
			PlanetMaterial.SCALE.optionalFieldOf("scale").forGetter(ContinuumTerrain::scale)
	).apply(instance, ContinuumTerrain::new));
	private static final CodecHolder<ContinuumTerrain> CODEC_HOLDER = CodecHolder.of(CODEC);

	public static void register() {
		ArchonRouteMaterial.register();
		LegacyHaloTerrain.register();
		PlanetMaterial.register();
		TechCityCommand.register();
		CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
				dispatcher.register(CommandManager.literal("drmdhalo")
						.executes(ctx -> EarthHalo.locate(ctx.getSource()))));
		CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
				dispatcher.register(CommandManager.literal("drmdbabel").executes(ctx -> {
					var source=ctx.getSource();
					var world=source.getWorld();
					var site=com.terminaldetector.drmd.world.babel.BabelSystem.site(world);
					if (site==null) {
						source.sendError(Text.literal("Babel доступна в масштабных профилях Континуума"));
						return 0;
					}
					source.sendFeedback(()->Text.literal("Babel · южный вход XYZ "
							+ site.x()+" "+(site.y()+1)+" "+(site.z()+320)
							+" · ось X "+site.x()+" Z "+site.z()
							+" · основание Y "+site.y()+" · верх Y "+site.topY()
							+" · нижний комплекс Y "+site.bottomY()
							+" · причал XYZ "+site.x()+" "+(site.y()+BabelHarbour.DECK_Y+1)
							+" "+(site.z()-BabelHarbour.LANDING)), false);
					return 1;
				})));
		CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
				dispatcher.register(CommandManager.literal("drmdlunarroute")
						.then(CommandManager.literal("debris").executes(ctx -> LunarDebrisBelt.locate(ctx.getSource())))
						.executes(ctx -> {
					var source=ctx.getSource();
					var scale=PlanetScale.of(source.getWorld());
					if (scale==null) {
						source.sendError(Text.literal("Лунные районы доступны в масштабных профилях Континуума"));
						return 0;
					}
					var plan=LunarDistricts.of(scale);
					var route=LunarTransferRoute.of(scale);
					String stations=java.util.stream.IntStream.range(0,LunarTransferRoute.STATIONS)
							.mapToObj(i->Integer.toString(route.deck(i))).collect(java.util.stream.Collectors.joining(" / "));
					source.sendFeedback(()->Text.translatable("message.drmd.lunar.transfer",stations,
							ArchonMoon.CENTER_X,ArchonMoon.CENTER_Z,scale.moonTopY()),false);
					source.sendFeedback(()->Text.literal("Вход с нижнего полюса XYZ "+ArchonMoon.CENTER_X
							+" "+ContinuumAltitudeProfile.MOON_BASE_Y+" "+ArchonMoon.CENTER_Z
							+" · западные ангары X "+LunarDistricts.bayX()+" Z "+LunarDistricts.bayZ()
							+" · обратный путь по поднятой северной галерее"),false);
					source.sendFeedback(()->Text.literal("Высоты выходов по меткам Y · L1 Внешний пост "+plan.altitude(0)
							+" · L2 Стыковочный узел "+plan.altitude(1)+" · L3 Сборка "+plan.altitude(2)
							+" · L4 Лаборатория "+plan.altitude(3)+" · L5 Командный пост "+plan.altitude(4)
							+" · L6 Щит "+plan.altitude(5)+" · L7 Реакторная ферма "+plan.altitude(6)),false);
					return 1;
				})));
		ForgeRegistries.register(Registries.DENSITY_FUNCTION_TYPE, Identifier.of(DescentMod.MOD_ID, "continuum_terrain"), CODEC);
	}

	@Override
	public double sample(NoisePos pos) {
		int y = pos.blockY();
		if (scale.isPresent()) {
			var profile = scale.get();
			if (LunarTransferRoute.transferSpace(profile,y))
				return LunarTransferRoute.of(profile).reserve(pos.blockX(), y, pos.blockZ()) ? 1.0 : -1.0;
			if (y >= ContinuumAltitudeProfile.MOON_BASE_Y)
				return archonDensity(pos, profile);
			if (BabelComplex.candidate(pos.blockX(), y, pos.blockZ())
					&& BabelComplex.site(profile, PlanetCoast.seed(fault)).reserve(pos.blockX(), y, pos.blockZ()))
				return 1.0;
			if (y < SURFACE_LIMIT_Y) return planetDensity(pos, profile);
		}
		if (y >= SURFACE_LIMIT_Y) return upperDensity(pos, y);
		if (y <= BOTTOM_Y + 16) return 1.0;

		double density = 1.0;
		if (y > CRUST_BLEND_BOTTOM) {
			double surface = MathHelper.clamp(ground.sample(pos), -1.0, 1.0);
			double surfaceCap = (SURFACE_LIMIT_Y - y) / 16.0 - 1.0;
			double blend = MathHelper.clamp(
					(double) (y - CRUST_BLEND_BOTTOM) / (CRUST_BLEND_TOP - CRUST_BLEND_BOTTOM), 0.0, 1.0);
			density = MathHelper.lerp(blend, density, Math.min(surface, surfaceCap));
			if (density < 1.0 && y < SPAWN_LANDING_CREST_Y) {
				density = Math.max(density, spawnLanding(pos.blockX(), y, pos.blockZ()));
			}
		}
		if (y < FAULT_TOP) {
			density = Math.min(density, underground(pos, y));
		}
		if (y >= SHAFT_BOTTOM_Y) {
			double dx = (double) pos.blockX() - SHAFT_X;
			double dz = (double) pos.blockZ() - SHAFT_Z;
			if (Math.abs(dx) < 28 && Math.abs(dz) < 28) {
				// A single connected exploration shaft. Its walls drift without closing the center.
				double driftX = 4.0 * MathHelper.clamp(fault.sample(pos), -1.0, 1.0);
				double driftZ = 4.0 * MathHelper.clamp(gallery.sample(pos), -1.0, 1.0);
				double wall = (Math.hypot(dx - driftX, dz - driftZ) - SHAFT_RADIUS) / SHAFT_WALL_SCALE;
				double floor = (SHAFT_BOTTOM_Y - y) / SHAFT_WALL_SCALE;
				density = Math.min(density, Math.max(wall, floor));
			}
		}
		return MathHelper.clamp(density, -1.0, 1.0);
	}

	private double planetDensity(NoisePos pos, PlanetScale profile) {
		int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
		if (TechCity.reserve(x,y,z)) return 1;
		if (CoastStation.reserve(x,y,z) || EarthHalo.reserve(profile,x,y,z)) return 1;
		if (DistrictSettlement.near(profile,x,y,z)!=null) return 1;
		double depth = profile.depth(x, y, z);
		if (depth < -48) return -1;
		double wall = PlanetGeology.passage(profile, x, y, z);
		if (wall <= -6) return -1;
		double density = 1;
		// At depth >= 9 even the sea floor bound yields density >= 1.
		// Below the crust the gallery seal (96 - depth) / 12 guarantees
		// the same saturation through depth 84. Keep the wall clamp below.
		if (depth < 8 + PlanetCoast.SEA_DEPTH) {
			// Fill the union of crust and sea. The surface rule chooses the actual
			// material, so neither vacuum nor buried galleries use a global aquifer.
			double relief = PlanetCoast.height(profile,x,y,z,depth,PlanetCoast.seed(fault));
			density = (depth + Math.max(relief,-PlanetCoast.SEA_DEPTH)) / 8;
		} else if (depth > 84 && wall > 6) {
			double ratio = depth / profile.earthRadius();
			double width = .105 + .06 * ratio;
			double tube = (Math.abs(gallery.sample(pos)) - width) * 11;
			if (tube < 1) tube = Math.max(tube,(Math.abs(crosscut.sample(pos)) - width)*11);
			double fissure = (Math.abs(fault.sample(pos)) - .03) * 16;
			density = Math.max(Math.min(tube, fissure), Math.max((96-depth)/12, (12-wall)/6));
		}
		return Math.clamp(Math.min(density,wall/6), -1, 1);
	}

	private double upperDensity(NoisePos pos, int y) {
		if (y < ContinuumAltitudeProfile.END_START_Y) return -1.0;

		if (y >= ContinuumAltitudeProfile.MOON_BASE_Y) {
			var moon = ContinuumAltitudeProfile.moonBounds(cubicMoon);
			if (y >= moon.maxY() || lunarRoughness.isEmpty()
					|| !moon.containsColumn(pos.blockX(), pos.blockZ())) return -1.0;
			return cubicMoon ? archonDensity(pos) : lunarDensity(pos, y, moon);
		}
		if (y >= 3_300) return -1.0;

		double density = Math.max(stationDensity(pos), ContinuumEndTerrain.density(pos.blockX(), y, pos.blockZ()));
		for (Asteroid asteroid : ORBITAL_ASTEROIDS)
			density = Math.max(density, asteroid.sample(pos, fault));
		return density;
	}

	private double archonDensity(NoisePos pos) {
		return archonDensity(pos, null);
	}

	private double archonDensity(NoisePos pos, PlanetScale profile) {
		int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
		int center = profile == null ? ArchonMoon.CENTER_Y : profile.moonCenterY();
		int localY = y - center + ArchonMoon.CENTER_Y;
		double depth = profile == null ? ArchonMoon.surfaceDepth(x, y, z) : profile.moonDepth(x+.5,y+.5,z+.5);
		if (depth <= 0) return -1.0;
		if (profile!=null && LunarDistricts.nearby(x,y,z,center)) {
			// West-side gallery ends reserve their caps in NOISE. Where a cap
			// meets the pilot bore its centre must already be air at this stage.
			int u=x-ArchonMoon.CENTER_X, v=z-ArchonMoon.CENTER_Z;
			if (u*u+v*v<=64) return -1.0;
			double district=LunarDistricts.of(profile).density(x,y,z);
			if (!Double.isNaN(district)) return district;
		}
		double surface = 1.0;
		if (depth < ArchonMoon.MAX_RELIEF + 8) {
			double dx = x - ArchonMoon.CENTER_X, dz = z - ArchonMoon.CENTER_Z;
			double relief = ArchonMoon.reliefLimit(dx * dx + dz * dz);
			double cut = relief == 0 ? 0 : relief
					* MathHelper.clamp(.5 + .5 * lunarRoughness.orElse(gallery).sample(pos), 0, 1);
			surface = (depth - cut) / 8;
		}

		double wall = profile==null ? ArchonMoon.routeWall(x,y,z,center)
				: ArchonMoon.polarWall(x,y,z,center);
		if (wall <= -8) return -1.0;
		double interior = 1.0;
		boolean hatch = ArchonMoon.opensIntoCoreGallery(x, localY, z);
		if ((wall >= 10 || hatch) && depth > 36) {
			var layer = profile == null ? ArchonMoon.layerAt(x, y, z, depth)
					: profile.moonLayer(x,y,z);
			if (layer == ArchonMoon.Layer.REACTOR) {
				interior = ArchonMoon.coreDensity(x, localY, z);
			} else if (layer != ArchonMoon.Layer.SHIELD) {
				double throat = switch (layer) {
					case CRUST -> .18;
					case LOGISTICS -> .15;
					case INDUSTRY -> .1;
					case RESEARCH -> .125;
					default -> .08;
				};
				double cave = (Math.abs(gallery.sample(pos)) - throat) * 10;
				if (cave < 1) cave = Math.max(cave, (Math.abs(crosscut.sample(pos)) - throat) * 10);
				interior = Math.max(cave, (44 - depth) / 8);
			}
			if (!hatch) interior = Math.max(interior, (18 - wall) / 8);
		}
		return MathHelper.clamp(Math.min(surface, Math.min(interior, wall / 6)), -1, 1);
	}

	private double lunarDensity(NoisePos pos, int y, ContinuumAltitudeProfile.MoonBounds moon) {
		int base = moon.minY();
		int surface = moon.surfaceY();
		double density = Math.min(1.0, (y - base) / 8.0);
		if (y >= surface - 64) {
			double height = LunarTerrain.surfaceHeight(surface, pos.blockX(), pos.blockZ(),
					lunarRoughness.orElseThrow().sample(pos));
			density = Math.min(density, (height - y) / 8.0);
		} else if (y >= base + 48) {
			// Leave continuous exterior and landing surfaces. Two intersecting noises cut the interior.
			double seal = Math.min((y - base - 48.0) / 8.0, (surface - 64.0 - y) / 8.0);
			double cave = Math.max(Math.abs(gallery.sample(pos)) - 0.075, Math.abs(crosscut.sample(pos)) - 0.085);
			density = Math.min(density, Math.max(-seal, 12.0 * cave));
		}
		return MathHelper.clamp(density, -1.0, 1.0);
	}

	/** Bounded shell with a chamber and a doorway through its west face. */
	private static double stationDensity(NoisePos pos) {
		double x = pos.blockX() - 208.0;
		double y = pos.blockY() - 2_260.0;
		double z = pos.blockZ() + 104.0;
		// Leave at least one solid lattice sample above and below the room.
		double shell = Math.min(26 - Math.abs(x), Math.min(24 - Math.abs(y), 18 - Math.abs(z)));
		double room = Math.min(21 - Math.abs(x), Math.min(8 - Math.abs(y), 13 - Math.abs(z)));
		double entry = Math.min(-x - 18, Math.min(4 - Math.abs(y), 6 - Math.abs(z)));
		return MathHelper.clamp(Math.min(shell, -Math.max(room, entry)) / 4.0, -1.0, 1.0);
	}

	private record Asteroid(int x, int y, int z, int rx, int ry, int rz) {
		double sample(NoisePos pos, DensityFunction roughness) {
			double dx = (pos.blockX() - (double) x) / rx;
			double dy = (pos.blockY() - (double) y) / ry;
			double dz = (pos.blockZ() - (double) z) / rz;
			double distance = dx * dx + dy * dy + dz * dz;
			if (distance >= 1.45) return -1.0;
			return MathHelper.clamp((1.0 - distance) * 4.0 + 0.45 * roughness.sample(pos), -1.0, 1.0);
		}
	}

	private static double spawnLanding(int x, int y, int z) {
		// An empty spawn target samples the origin chunk. Leave enough dry ground for its spawn radius.
		double dx = (double) x - SPAWN_CENTER;
		double dz = (double) z - SPAWN_CENTER;
		double radiusSquared = (dx * dx + dz * dz) / (SPAWN_LANDING_RADIUS * SPAWN_LANDING_RADIUS);
		if (radiusSquared >= 1.0) return -1.0;

		// Start level at the crest, then slope below the water line before joining the old seafloor.
		double groundY = SPAWN_LANDING_CREST_Y - 148.0 * radiusSquared * radiusSquared * radiusSquared;
		return Math.min((groundY - y) / 8.0, (1.0 - radiusSquared) * 4.0);
	}

	private double underground(NoisePos pos, int y) {
		double depth = (double) (FAULT_TOP - y) / (FAULT_TOP - BOTTOM_Y);
		double throat = MathHelper.lerp(depth, 0.18, 0.06);
		double distanceToGallery = (Math.abs(gallery.sample(pos)) - throat) * 8.0;
		if (distanceToGallery < 1.0) {
			// Intersect two folded volumes to get tubes rather than cutting an entire plane.
			distanceToGallery = Math.max(distanceToGallery, (Math.abs(crosscut.sample(pos)) - throat) * 8.0);
		}
		double topSeal = (y - FAULT_TOP + 16.0) / 16.0;
		double bottomSeal = (BOTTOM_Y + 64.0 - y) / 16.0;
		double cave = Math.max(distanceToGallery, Math.max(topSeal, bottomSeal));
		if (y < FAULT_BOTTOM || cave <= -1.0) return cave;
		double width = MathHelper.lerp(depth, 0.037, 0.019);
		double fissure = (Math.abs(fault.sample(pos)) - width) * 12.0;
		double fissureBottomSeal = (FAULT_BOTTOM - y + 32.0) / 32.0;
		return Math.min(cave, Math.max(fissure, Math.max(topSeal, fissureBottomSeal)));
	}

	@Override
	public DensityFunction apply(DensityFunctionVisitor visitor) {
		return visitor.apply(new ContinuumTerrain(ground.apply(visitor), gallery.apply(visitor),
				crosscut.apply(visitor), fault.apply(visitor), lunarRoughness.map(density -> density.apply(visitor)), cubicMoon, scale));
	}

	@Override
	public double minValue() {
		return -1.0;
	}

	@Override
	public double maxValue() {
		return 1.0;
	}

	@Override
	public CodecHolder<? extends DensityFunction> getCodecHolder() {
		return CODEC_HOLDER;
	}
}
