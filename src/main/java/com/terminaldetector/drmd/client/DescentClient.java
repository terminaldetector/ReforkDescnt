package com.terminaldetector.drmd.client;

import com.terminaldetector.drmd.world.level.WorldModeAuthority;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.flight.FlightBodyClient;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.render.ModEntityRenderers;
import com.terminaldetector.drmd.client.render.WeaponViewRenderer;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.workshop.ClusterModule;
import com.terminaldetector.drmd.workshop.ConstructionRegistry;
import com.terminaldetector.drmd.workshop.WorkshopScreen;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;

public class DescentClient {
	/** True once the pilot has toggled flight themselves — suppresses the join auto-arm for the rest of the session. */
	private static boolean userFlightChoice;
	/** True once any SyncPayload arrived — force-arm must not fight intentional H-off. */
	private static boolean sawSync;
	/** Ticks until the next join auto-arm retry is allowed; 0 = due now. */
	private static int enableRetryCooldown;
	/** Last player Y for seam-teleport predictor snap. */
	private static double lastY = Double.NaN;

	/**
	 * Landmark wire records to the client's own form.
	 *
	 * <p>The kind arrives as an ordinal, so a server running a different build could name one this
	 * client has never heard of. Those are dropped rather than guessed at — an out-of-range ordinal
	 * would otherwise take down the receiver thread with an array index.
	 */
	private static java.util.List<com.terminaldetector.drmd.client.planet.HorizonLandmark> horizonLandmarks(
			ModNetworking.PlanetPayload payload) {
		var kinds = com.terminaldetector.drmd.world.gen2.MacroEntry.Kind.values();
		var out = new ArrayList<com.terminaldetector.drmd.client.planet.HorizonLandmark>(
				payload.landmarks().size());
		for (var l : payload.landmarks()) {
			if (l.kind() < 0 || l.kind() >= kinds.length) continue;
			out.add(new com.terminaldetector.drmd.client.planet.HorizonLandmark(
					l.x(), l.y(), l.z(), l.sizeX(), l.sizeY(), l.sizeZ(), l.colour(), kinds[l.kind()]));
		}
		return out;
	}

	/** Call when the pilot locally chooses toggle — suppress join force-arm. */
	public static void markUserFlightChoice() {
		userFlightChoice = true;
	}

	public void onInitializeClient() {
        com.terminaldetector.drmd.world.contraption.mech.MechHangarItem.installClient(() ->
                MinecraftClient.getInstance().setScreen(new com.terminaldetector.drmd.client.screen.MechHangarScreen()));
        com.terminaldetector.drmd.client.flight.BodySpatialClient.register();
        com.terminaldetector.drmd.client.flight.BoardingClient.register();
        com.terminaldetector.drmd.client.flight.UfoControlClient.register();
        FlightBodyClient.register();
        com.terminaldetector.drmd.client.hud.TerrainMap3d.registerImpactMarkers();
        ClientPlayNetworking.registerGlobalReceiver(com.terminaldetector.drmd.network.BabelSync.Snapshot.ID,(payload,ctx)->{
            var connection=ctx.client().getNetworkHandler();
            ctx.client().execute(()->{
                if(connection!=null && connection==ctx.client().getNetworkHandler())
                    com.terminaldetector.drmd.network.BabelSync.receive(payload);
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(com.terminaldetector.drmd.network.IntelSync.Snapshot.ID,(payload,ctx)->{
            var connection=ctx.client().getNetworkHandler();
            ctx.client().execute(()->{
                if(connection!=null && connection==ctx.client().getNetworkHandler())
                    com.terminaldetector.drmd.network.IntelSync.receive(payload);
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(com.terminaldetector.drmd.network.SubspaceSync.Snapshot.ID,(payload,ctx)->{
            var connection=ctx.client().getNetworkHandler();
            ctx.client().execute(()->{
                if(connection!=null && connection==ctx.client().getNetworkHandler())
                    com.terminaldetector.drmd.network.SubspaceSync.receive(payload);
            });
        });
        com.terminaldetector.drmd.client.flight.BodyEditClient.register();
        com.terminaldetector.drmd.world.contraption.StemCollision.bindClient(
                () -> DescentClientState.physicsProfile == com.terminaldetector.drmd.physics.PhysicsProfile.EXPANDED);
		com.terminaldetector.drmd.world.access.CubicAvailability.bindClientThread(
				()->net.minecraft.client.MinecraftClient.getInstance().isOnThread());
		com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
				client->com.terminaldetector.drmd.world.access.CubeLifecycle.clientTick(client.world));
		ClientTickEvents.START_CLIENT_TICK.register(client ->
				com.terminaldetector.drmd.weapon.projectile.ProjectileTracerBudget.CLIENT.begin(
						client.world == null ? null : client.gameRenderer.getCamera().getPos()));
		DescentConfig.load();
        ClientTickEvents.END_CLIENT_TICK.register(com.terminaldetector.drmd.client.screen.SolRequirementsScreen::checkTitle);
        com.terminaldetector.drmd.client.render.terrain.MicroDebris.register();
		ClientPlayNetworking.registerGlobalReceiver(WorldModeAuthority.ProfilePayload.ID, (payload, context) -> {
			var connection = context.client().getNetworkHandler();
			context.client().execute(() -> {
				if (connection != null && connection == context.client().getNetworkHandler()) {
					WorldModeAuthority.setClientProfile(payload);
				}
			});
		});
        com.terminaldetector.drmd.client.presentation.ScenePresentation.register();
        com.terminaldetector.drmd.client.light.SceneLights.register();
        ClientPlayNetworking.registerGlobalReceiver(ModNetworking.PhysicsProfilePayload.ID,(payload,context)->context.client().execute(()->{
            DescentClientState.physicsProfile=com.terminaldetector.drmd.physics.PhysicsProfile.parse(payload.profile());
            DescentClientState.physicsCanChange=payload.canChange();
        }));
		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.DroneLoadoutPayload.ID,(payload,context)->context.client().execute(()->{var p=context.client().player;if(p!=null)com.terminaldetector.drmd.inventory.DroneLoadout.load(p,payload.nbt());}));
        DescentKeybinds.register();
		ModEntityRenderers.register();
		com.terminaldetector.drmd.client.render.ShotRenderLayers.register();
        com.terminaldetector.drmd.client.portal.SurfaceComposite.register();
		com.terminaldetector.drmd.client.render.ShotFxRenderer.register();
		WeaponViewRenderer.register();
		com.terminaldetector.drmd.client.render.CockpitRenderer.register();
		// No seam curtain. It painted a two-colour checkerboard across every layer boundary within
		// 120 blocks, which put a blue-green grid over the ground at Y 40 — where the game is played.
		// A boundary the player can see is a boundary; the column is meant to read as one space.
		com.terminaldetector.drmd.client.sky.OrbitalBeltSkyRenderer.register();
		com.terminaldetector.drmd.client.sky.CoreSkyDome.register();
		com.terminaldetector.drmd.client.planet.PlanetFloorRenderer.register();
        com.terminaldetector.drmd.client.render.SubspacePrism.register();
		// Physical UFOs render through the shared BlockBody renderer.
		com.terminaldetector.drmd.client.render.MegaBeamViewRenderer.register();
		com.terminaldetector.drmd.client.render.ConstructScaffoldRenderer.register();
        com.terminaldetector.drmd.client.render.BuildToolPreview.register();
		com.terminaldetector.drmd.client.smoke.SmokeRenderer.register();
		// First, so the frame's matrices are captured before either view can overwrite the context.
		com.terminaldetector.drmd.client.portal.OffscreenWorldView.register();
		com.terminaldetector.drmd.client.portal.MirrorReflectionRenderer.register();
		com.terminaldetector.drmd.client.portal.PortalShotRenderer.register();
		com.terminaldetector.drmd.client.portal.PortalSeeThroughRenderer.register();
        com.terminaldetector.drmd.client.render.GravityMobPose.register();
        com.terminaldetector.drmd.client.flight.GuidedMissileClient.register();
		registerRenderLayers();
		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.WeaponLoadPayload.ID, (payload, context) ->
                context.client().execute(() -> com.terminaldetector.drmd.client.render.WeaponLoadState.accept(payload.ownerId(),payload.owner(),payload.load())));
        ClientPlayNetworking.registerGlobalReceiver(ModNetworking.BlastChipPayload.ID, (payload, context) ->
                context.client().execute(() -> com.terminaldetector.drmd.client.render.terrain.MicroDebris.blast(
                        new net.minecraft.util.math.Vec3d(payload.x(), payload.y(), payload.z()),
                        net.minecraft.block.Block.getStateFromRawId(payload.state()))));
        ClientPlayNetworking.registerGlobalReceiver(ModNetworking.DragonBeamPayload.ID, (payload, context) ->
                context.client().execute(() -> {
                    var world = context.client().world;
                    if (world != null && world.getEntityById(payload.dragon()) instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity dragon)
                        com.terminaldetector.drmd.client.render.DragonBeamRenderer.accept(dragon, payload);
                }));
        ClientPlayNetworking.registerGlobalReceiver(ModNetworking.ShotFxPayload.ID, (payload, context) ->
				context.client().execute(() -> com.terminaldetector.drmd.client.render.ShotFxRenderer.add(payload)));

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.PortalFramePayload.ID, (payload, context) ->
			context.client().execute(() -> {
				var player = context.client().player;
				if (player == null) return;
				com.terminaldetector.drmd.client.flight.ShipAttitudeClient.portalEpoch = payload.epoch();
				com.terminaldetector.drmd.client.flight.DescentFlightMotion.clear();
				if (DescentClientState.enabled) {
					com.terminaldetector.drmd.client.flight.ShipAttitudeClient.acceptPortalFrame(player, payload.forward(), payload.up());
					com.terminaldetector.drmd.client.flight.DescentFlightMotion.onServerVelocity(
						(float) payload.velocity().x, (float) payload.velocity().y, (float) payload.velocity().z);
				}
				player.setVelocity(payload.velocity());
			}));
		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.SyncPayload.ID, (payload, context) ->
				context.client().execute(() -> applySync(payload, context.client())));

        ClientPlayNetworking.registerGlobalReceiver(ModNetworking.ConstructionPayload.ID, (payload, context) ->
                context.client().execute(() -> {
                    String id=ConstructionRegistry.normalize(payload.weaponId());
                    ConstructionRegistry.acceptClientOverride(id,ClusterModule.listFromNbt(payload.modules()));
                    if(context.client().currentScreen instanceof com.terminaldetector.drmd.workshop.WorkshopScreen workshop)
                        workshop.constructionAccepted(id);
                }));

		// Seed, scars and the landmark catalogue: everything the voxel horizon needs, sent once
		// rather than streamed.
		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.PlanetPayload.ID, (payload, context) ->
				{
					var receivingConnection = context.client().getNetworkHandler();
					context.client().execute(() -> {
						if (receivingConnection == null || context.client().getNetworkHandler() != receivingConnection) return;
						com.terminaldetector.drmd.client.planet.PlanetClientState.INSTANCE.apply(
								payload.seed(), payload.scarCells(), horizonLandmarks(payload), payload.pendingColumns());
					});
				});

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.BridgeViewPayload.ID, (payload, context) -> {
			var client = context.client();
			var connection = client.getNetworkHandler();
			var world = client.world;
			var player = client.player;
			client.execute(() -> {
				if (connection == null || connection != client.getNetworkHandler() || player == null
						|| player != client.player || !player.isAlive() || player.isSpectator()
						|| world == null || world != client.world || !payload.dimension().equals(world.getRegistryKey().getValue())) return;
				com.terminaldetector.drmd.client.flight.BridgeView.open(payload.bodyId(), payload.selected(), payload.cameras());
			});
		});

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.CoastStationPayload.ID, (payload, context) -> {
			var client = context.client();
			var connection = client.getNetworkHandler();
			var world = client.world;
			client.execute(() -> {
				if (connection != null && connection == client.getNetworkHandler() && world == client.world)
					com.terminaldetector.drmd.client.planet.PlanetClientState.INSTANCE.acceptCoast(world, payload.center());
			});
		});

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.ReliefPayload.ID, (payload, context) -> {
			var connection = context.client().getNetworkHandler();
			context.client().execute(() -> {
				if (connection != null && connection == context.client().getNetworkHandler())
					com.terminaldetector.drmd.client.planet.PlanetClientState.INSTANCE.acceptRelief(payload.relief());
			});
		});

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.SurfacePayload.ID, (payload, context) ->
				{
					var receivingConnection = context.client().getNetworkHandler();
					context.client().execute(() -> {
						if (receivingConnection == null || context.client().getNetworkHandler() != receivingConnection) return;
						com.terminaldetector.drmd.client.planet.PlanetClientState.INSTANCE.acceptSection(
								payload.key(), payload.data());
					});
				});

        ClientPlayNetworking.registerGlobalReceiver(ModNetworking.ConstructionModePayload.ID,(payload,context)->
            context.client().execute(()->com.terminaldetector.drmd.client.build.ScaffoldClientState.INSTANCE.setConstructionMode(payload.active())));

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.ScaffoldPayload.ID, (payload, context) ->
				context.client().execute(() -> com.terminaldetector.drmd.client.build.ScaffoldClientState.INSTANCE.set(
						payload.active(), payload.shapeId(), payload.positions())));

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.ReactorSyncPayload.ID, (payload, context) ->
				context.client().execute(() ->
						com.terminaldetector.drmd.client.sync.ClientReactorSync.INSTANCE.apply(payload)));

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.UfoMotionPayload.ID, (payload, context) ->
				context.client().execute(() ->
						com.terminaldetector.drmd.client.sync.ClientSkyUfoMotionSync.INSTANCE.apply(payload)));

		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.FatePayload.ID, (payload, context) ->
				context.client().execute(() -> {
					DescentClientState.worldFate = payload.fate() == null ? "CONTINUING" : payload.fate();
					DescentClientState.fateDecayTicks = payload.decayTicks();
					if (DescentClientState.isVoidEnding()) {
						DescentClientState.enabled = true;
						var p = context.client().player;
						if (p != null && !com.terminaldetector.drmd.client.flight.ShipAttitudeClient.isPrimed()) {
							com.terminaldetector.drmd.client.flight.ShipAttitudeClient.resetFromPlayer(p);
						}
					}
				}));

		// Pause-menu button: GameMenuScreenMixin.addDrawableChild (reliable).
		// Keybind below opens the same screen in-world without Esc.

		com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
				(handler, client) -> {
					WorldModeAuthority.setClientProfile(null);
					com.terminaldetector.drmd.client.hud.TerrainMap3d.close();
                    com.terminaldetector.drmd.network.BabelSync.receive(null);
                    com.terminaldetector.drmd.network.IntelSync.receive(null);
                    com.terminaldetector.drmd.network.SubspaceSync.receive(null);
					DescentClientState.resetSession();
					com.terminaldetector.drmd.client.planet.PlanetClientState.INSTANCE.clear();
					userFlightChoice = false;
					sawSync = false;
					enableRetryCooldown = 0;
					lastY = Double.NaN;
				});

		com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents.JOIN.register(
				(handler, sender, client) -> client.execute(() -> {
					com.terminaldetector.drmd.client.flight.ShipAttitudeClient.portalEpoch = 0;
					userFlightChoice = false;
					sawSync = false;
					enableRetryCooldown = 0;
					lastY = Double.NaN;
					// Reuse an already received client mirror; the server owns a separate store.
					var p = client.player;
					if (p != null && com.terminaldetector.drmd.DescentPlayerData.get(p).isEnabled()) {
						DescentClientState.enabled = true;
						com.terminaldetector.drmd.client.flight.ShipAttitudeClient.resetFromPlayer(p);
					}
				}));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null || client.getNetworkHandler() == null) return;
			// Pick up an already received client mirror if the render state is still cold.
			if (!DescentClientState.enabled
					&& com.terminaldetector.drmd.DescentPlayerData.get(client.player).isEnabled()) {
				DescentClientState.enabled = true;
				com.terminaldetector.drmd.client.flight.ShipAttitudeClient.resetFromPlayer(client.player);
			}
			// Retry every 3s while no SyncPayload has ever arrived — never re-arm after H-off / sync.
			// A single attempt raced the server's own onPlayerJoin often enough on a freshly created
			// world (megacity/technogenic-sea/etc. region binding plus spawn-region prep can run past
			// the 3s mark) that a dropped or too-early "enable" request left the pilot stuck reading
			// disabled for the rest of the session with no further recovery attempt.
			if (!WorldModeAuthority.isVanilla(client.world) && !DescentClientState.enabled && !userFlightChoice && !sawSync
					&& client.player.age > 60) {
				if (enableRetryCooldown <= 0) {
					ClientPlayNetworking.send(new ModNetworking.ActionPayload("enable"));
					enableRetryCooldown = 60;
				} else {
					enableRetryCooldown--;
				}
			}
			// Seam teleport yanks Y; soft SyncPayload blend leaves the predictor fighting for seconds.
			double y = client.player.getY();
			if (DescentClientState.enabled && !FlightBodyClient.ownsVelocity(client.world)
					&& !Double.isNaN(lastY) && Math.abs(y - lastY) > 12.0) {
				com.terminaldetector.drmd.client.flight.DescentFlightMotion.snapToServerVelocity(
						DescentClientState.velX, DescentClientState.velY, DescentClientState.velZ);
			}
			lastY = y;
			DescentKeybinds.tick(client);
			com.terminaldetector.drmd.client.gravity.FootGravityCamera.tickClient();
			if (DescentClientState.enabled) {
				// Self-heal: travel mixin needs a primed basis or the hull sits dead.
				if (!DescentClientState.attitudeValid
						|| !com.terminaldetector.drmd.client.flight.ShipAttitudeClient.isPrimed()) {
					com.terminaldetector.drmd.client.flight.ShipAttitudeClient.resetFromPlayer(client.player);
				}
				DescentKeybinds.sendInput(client);
			}
		});
	}

	/** Alpha-bearing DRMD blocks need a non-solid layer or their textures render opaque. */
	private static void registerRenderLayers() {
		com.terminaldetector.drmd.forge.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlocks(
				net.minecraft.client.render.RenderLayer.getTranslucent(),
				com.terminaldetector.drmd.entity.ModWorldBlocks.LASER_BARRIER,
				com.terminaldetector.drmd.entity.ModBlocks.SUBSPACE_GLASS,
				com.terminaldetector.drmd.entity.ModBlocks.SUBSPACE_DARK,
				com.terminaldetector.drmd.entity.ModBlocks.COMBAT_ZONE);
		com.terminaldetector.drmd.forge.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlocks(
				net.minecraft.client.render.RenderLayer.getCutout(),
				com.terminaldetector.drmd.entity.ModWorldBlocks.GRAVITY_TORCH);
	}

	public static void openWorkshop() {
		MinecraftClient.getInstance().setScreen(new WorkshopScreen());
	}

	public static void openShipCustomize() {
		com.terminaldetector.drmd.client.screen.UnifiedInventoryScreen.open();
	}

	/** Pause / keybind entry into client 6DoF options. */
	public static void openSettings() {
		MinecraftClient mc = MinecraftClient.getInstance();
		mc.setScreen(new com.terminaldetector.drmd.client.screen.DescentSettingsScreen(mc.currentScreen));
	}

	/** Apply authoritative flight HUD sync on the client thread. */
	private static void applySync(ModNetworking.SyncPayload payload, MinecraftClient client) {
        // A continuing 6DoF state has the same upright collider. Inventory, energy
        // and speed updates do not require rebuilding it on every synchronization.
        boolean refreshDimensions = !sawSync || !DescentClientState.enabled || !payload.enabled()
                || DescentClientState.footGravity || payload.footGravity();
		sawSync = true;
		userFlightChoice = true; // sync settled arm state — never force-arm over it
		boolean wasEnabled = DescentClientState.enabled;
		DescentClientState.enabled = payload.enabled();
		DescentClientState.energy = payload.energy();
		DescentClientState.energyMax = payload.energyMax();
		DescentClientState.shield = payload.shield();
		DescentClientState.shieldMax = payload.shieldMax();
		if (!DescentClientState.attitudeValid) {
			DescentClientState.roll = payload.roll();
		}
		DescentClientState.speed = payload.speed();
		DescentClientState.rocketSub = payload.rocketSub();
		DescentClientState.preset = payload.preset();
		DescentClientState.gravy = payload.gravy();
		DescentClientState.dashCd = payload.dashCd();
		DescentClientState.gravityFactor = payload.gravityFactor();
		DescentClientState.alwaysRun = payload.alwaysRun();
		DescentClientState.flightAssist = payload.flightAssist();
		DescentClientState.radar = payload.radar();
		DescentClientState.footGravity = payload.footGravity();
		DescentClientState.localUx = payload.localUx();
		DescentClientState.localUy = payload.localUy();
		DescentClientState.localUz = payload.localUz();
		DescentClientState.velX = payload.velX();
		DescentClientState.velY = payload.velY();
		DescentClientState.velZ = payload.velZ();
		DescentClientState.accel = payload.accel();
		DescentClientState.drag = payload.drag();
		DescentClientState.maxSpeed = payload.maxSpeed();
		DescentClientState.allocEngines = payload.allocEngines();
		DescentClientState.afterburnerTier = com.terminaldetector.drmd.flight.AfterburnerTiers
				.clamp(payload.afterburnerTier());

		// Keep only the client mirror in lockstep; never mutate server authority here.
		var local = client.player;
		if (local != null) {
			com.terminaldetector.drmd.DescentPlayerData.get(local).setEnabled(payload.enabled());
		}

		if (local != null && payload.enabled() && !local.isSpectator()
				&& !FlightBodyClient.ownsVelocity(local.getWorld())) {
			// Native FlightBody packets already carry the reconciled velocity. The generic
			// state can still contain the integrator's pre-contact velocity for this tick.
			com.terminaldetector.drmd.client.flight.DescentFlightMotion.onServerVelocity(
					payload.velX(), payload.velY(), payload.velZ());
		}
		if (local != null) {
			com.terminaldetector.drmd.world.LocalOrientation.setUp(local.getUuid(),
					new Vec3d(payload.localUx(), payload.localUy(), payload.localUz()));
			if (payload.footGravity()) {
				com.terminaldetector.drmd.world.gravity.FootGravitySystem.adoptClient(
						local.getUuid(),
						new Vec3d(payload.localUx(), payload.localUy(), payload.localUz()));
			} else {
				com.terminaldetector.drmd.world.gravity.FootGravitySystem.clearClient(local.getUuid());
			}
		}
		if (local!=null && refreshDimensions) local.calculateDimensions();
        // Prime attitude whenever flight is on but the client basis is cold — not only on
		// the false→true edge (stale enabled=true across worlds skipped the prime).
		if (payload.enabled()) {
			boolean cold = !wasEnabled
					|| !DescentClientState.attitudeValid
					|| !com.terminaldetector.drmd.client.flight.ShipAttitudeClient.isPrimed();
			if (cold && local != null) {
				com.terminaldetector.drmd.client.flight.ShipAttitudeClient.resetFromPlayer(local);
				com.terminaldetector.drmd.client.gravity.FootGravityCamera.reset();
			}
		} else {
			DescentClientState.attitudeValid = false;
			com.terminaldetector.drmd.client.flight.ShipAttitudeClient.clear();
			com.terminaldetector.drmd.client.flight.DescentFlightMotion.clear();
		}
	}
}
