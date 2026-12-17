package com.terminaldetector.drmd.client.screen;
import com.terminaldetector.drmd.client.render.terrain.HybridTerrainModel;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.world.level.WorldModeAuthority;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * DRMD options — pause menu button, {@code ,} keybind, or Controls category.
 *
 * <p>Local render/feel toggles save to {@code drmd.properties} on every change (and on close).
 * Content scrolls so GUI-scale / short windows still reach every row.
 */
public class DescentSettingsScreen extends Screen {
	private static final int ROW = 22;
	private int contentTop = 36;
    private boolean singleColumn;
    private int panelLeft,panelWidth,contentHeight;
    private List<net.minecraft.text.OrderedText> hintLines=List.of();
	private static final int SECTION = 14;
    private final List<SettingRow> settings = new ArrayList<>();
    private record SettingRow(ClickableWidget widget, int layoutY) {}
	private static final String CUBISM_VIEW = "options.drmd.cubism_far_view";
	private static final String STOCK_HORIZON_WITH_DH = "options.drmd.planet_floor_with_dh";
	private final Screen parent;
	private final List<Heading> headings = new ArrayList<>();
	private int scroll;
    private ButtonWidget physicsButton, direct;
    private int nextVoxelStatus;
    private ButtonWidget flightButton;
    private ButtonWidget giveShip, giveKit;
    private Boolean shownFlight;
    private com.terminaldetector.drmd.physics.PhysicsProfile shownPhysics;
    private Boolean shownPhysicsPermission;
	private ButtonWidget cubismButton;
	private ButtonWidget stockHorizonButton;
	private String stockHorizonTooltip;
	private int viewBottom;

	private record Heading(int y, Text text) {}

	public DescentSettingsScreen(Screen parent) {
		super(Text.translatable("screen.drmd.settings"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		DescentConfig.reload();
        HybridTerrainModel.applyVoxelPreference(client);
		this.clearChildren();
		headings.clear();
        settings.clear();
        shownFlight = null;
        shownPhysicsPermission = null;

		int cx = this.width / 2;
		singleColumn=width<360;
        panelWidth=Math.min(420,width-20); panelLeft=(width-panelWidth)/2;
        int left=panelLeft;
        int right=panelLeft+(panelWidth+10)/2;
        int hintWidth = Math.max(100, width - 24);
        hintLines = new ArrayList<>();
        var optifine=OptiFineBridge.mode();
        if(optifine!=OptiFineBridge.Mode.ABSENT) {
            String mode=optifine.name().toLowerCase(java.util.Locale.ROOT);
            hintLines.addAll(textRenderer.wrapLines(Text.translatable("options.drmd.optifine."+mode),hintWidth));
        }
        var worldProfile = WorldModeAuthority.clientProfile();
        if (worldProfile != null) {
            var id = worldProfile.preset();
            var preset = Text.translatable("generator." + id.getNamespace() + "." + id.getPath());
            hintLines.addAll(textRenderer.wrapLines(Text.translatable("screen.drmd.world_profile.active",
                    preset, worldProfile.bottomY(), worldProfile.topY() - 1), hintWidth));
        }
        hintLines.addAll(textRenderer.wrapLines(Text.translatable("options.drmd.keys_hint"), hintWidth));
        contentTop=32+hintLines.size()*9+8;
        viewBottom = this.height - 32;
        int y = contentTop;
        y = addRow(y, SolUpdateScreen.languageButton(client, this::clearAndInit),
                ButtonWidget.builder(Text.translatable("drmd.updates.title"),
                        b -> client.setScreen(new SolUpdateScreen(this))).build());
		y = section(y, "options.drmd.settings.section.cockpit");
		y = addRow(y,
				toggle(left, y, "options.drmd.cockpit", DescentConfig.cockpit, v -> {
					DescentConfig.cockpit = v;
					DescentConfig.save();
				}),
				toggle(right, y, "options.drmd.instruments", DescentConfig.cockpitInstruments, v -> {
					DescentConfig.cockpitInstruments = v;
					DescentConfig.save();
				}));
		y = addRow(y,
				toggle(left, y, "options.drmd.hud", DescentConfig.hud, v -> {
					DescentConfig.hud = v;
					DescentConfig.save();
				}),
				toggle(right, y, "options.drmd.weapon_view", DescentConfig.weaponView, v -> {
					DescentConfig.weaponView = v;
					DescentConfig.save();
				}));
		y = addRow(y,
				new Slider(left, y, "options.drmd.hud_scale", DescentConfig.hudScale,
						DescentConfig.HUD_SCALE_MIN, DescentConfig.HUD_SCALE_MAX, "%.0f%%", 100f, v -> {
					float scale = Math.round(v * 100f) / 100f;
					if (DescentConfig.hudScale != scale) {
						DescentConfig.hudScale = scale;
						DescentConfig.save();
					}
				}),
				new Slider(right, y, "options.drmd.cockpit_opacity",
						DescentConfig.cockpitOpacity, 0.2f, 1.0f, "%.0f%%", 100f, v -> {
					DescentConfig.cockpitOpacity = v;
					DescentConfig.save();
				}));
		y = addRow(y, ButtonWidget.builder(Text.translatable("options.drmd.hud_colors"),
				button -> client.setScreen(new HudColorsScreen(this)))
				.tooltip(Tooltip.of(Text.translatable("options.drmd.hud_colors.tip")))
				.dimensions(left, y, panelWidth, 20).build(), null);
		y = section(y, "options.drmd.settings.section.world_view");
        physicsButton=ButtonWidget.builder(physicsLabel(),b->{
            var profile=DescentClientState.physicsProfile;
            if(profile!=null && DescentClientState.physicsCanChange)ClientPlayNetworking.send(new ModNetworking.ActionPayload(
                profile==com.terminaldetector.drmd.physics.PhysicsProfile.EXPANDED?"physics_standard":"physics_expanded"));
        }).dimensions(right,y,150,20).build();
        refreshPhysicsButton();
        y=addRow(y,toggle(left,y,"options.drmd.hybrid_render",DescentConfig.hybridRender,v->{
            DescentConfig.hybridRender=v;DescentConfig.save();refreshStockHorizonButton();
            refreshCubismButton();
            HybridTerrainModel.applyVoxelPreference(client);
            refreshDirect();
        }),physicsButton);
        y = addRow(y, ButtonWidget.builder(cutLabel(), button -> {
            DescentConfig.cutView = switch (DescentConfig.cutView) {
                case MATERIAL -> DescentConfig.CutView.RELIEF;
                case RELIEF -> mayInspect() ? DescentConfig.CutView.GHOST : DescentConfig.CutView.MATERIAL;
                case GHOST -> DescentConfig.CutView.MATERIAL;
            };
            HybridTerrainModel.applyVoxelPreference(client);
            DescentConfig.save();
            button.setMessage(cutLabel());
            refreshDirect();
        }).tooltip(Tooltip.of(Text.translatable("options.drmd.cuts.tip")))
                .dimensions(left, y, panelWidth, 20).build(), null);
        direct = ButtonWidget.builder(voxelLabel(), button -> {
            DescentConfig.voxelMode = DescentConfig.voxelMode.next();
            HybridTerrainModel.applyVoxelPreference(client);
            DescentConfig.save();
            button.setMessage(voxelLabel());
            refreshDirect();
        }).dimensions(left, y, 150, 20).build();
        refreshDirect();
        y = addRow(y, direct,
                voxelLimit("options.drmd.voxel_range", () -> DescentConfig.voxelDirectRange,
                        value -> DescentConfig.voxelDirectRange = value, 8, 16, 24, 32, 48, 64, 80, 96));
        y = addRow(y,
                voxelLimit("options.drmd.voxel_uploads", () -> DescentConfig.voxelPageBudget,
                        value -> DescentConfig.voxelPageBudget = value, 1, 4, 8, 16, 32, 64, 128, 256),
                voxelLimit("options.drmd.voxel_cache", () -> DescentConfig.voxelCachePages,
                        value -> DescentConfig.voxelCachePages = value, 64, 128, 256, 512, 1024, 2048, 4096));
        y = addRow(y,
                voxelLimit("options.drmd.smoke_budget", () -> DescentConfig.smokeBudget,
                        value -> DescentConfig.smokeBudget = value, 0, 4, 8, 12, 16, 24),
                voxelLimit("options.drmd.smoke_range", () -> DescentConfig.smokeRange,
                        value -> DescentConfig.smokeRange = value, 32, 64, 96, 128, 192, 256, 384));
        y = addRow(y,
                voxelLimit("options.drmd.micro_debris", () -> DescentConfig.microDebrisBudget,
                        value -> DescentConfig.microDebrisBudget = value, 0, 8, 16, 32, 48, 64, 96, 128),
                voxelLimit("options.drmd.micro_range", () -> DescentConfig.microDebrisRange,
                        value -> DescentConfig.microDebrisRange = value, 4, 8, 12, 16, 24, 32));
        y=addRow(y,
                ButtonWidget.builder(presentationLabel(),b->{
                    DescentConfig.presentationProfile=DescentConfig.presentationProfile.next();DescentConfig.save();b.setMessage(presentationLabel());
                    HybridTerrainModel.applyVoxelPreference(client);
                    refreshDirect();
                }).dimensions(left,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.presentation.tip"))).build(),
                ButtonWidget.builder(presentationSizeLabel(),b->{
                    DescentConfig.ps1SceneHeight=new com.terminaldetector.drmd.client.presentation.PresentationOptions(DescentConfig.presentationProfile,DescentConfig.ps1SceneHeight).nextHeight();
                    DescentConfig.save();b.setMessage(presentationSizeLabel());
                }).dimensions(right,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.presentation_size.tip"))).build());
        y=addRow(y,
                ButtonWidget.builder(presentationPaletteLabel(),b->{
                    DescentConfig.ps1ColorLevels=new com.terminaldetector.drmd.client.presentation.Ps1ColorOptions(DescentConfig.ps1ColorLevels,DescentConfig.ps1DitherStrength).nextLevels();
                    DescentConfig.save();b.setMessage(presentationPaletteLabel());
                }).dimensions(left,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_palette.tip"))).build(),
                ButtonWidget.builder(presentationDitherLabel(),b->{
                    DescentConfig.ps1DitherStrength=new com.terminaldetector.drmd.client.presentation.Ps1ColorOptions(DescentConfig.ps1ColorLevels,DescentConfig.ps1DitherStrength).nextDither();
                    DescentConfig.save();b.setMessage(presentationDitherLabel());
                }).dimensions(right,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_dither.tip"))).build());

        y=addRow(y,
                ButtonWidget.builder(presentationSnapLabel(),b->{
                    var geometry=DescentConfig.ps1Geometry;
                    DescentConfig.ps1Geometry=new com.terminaldetector.drmd.client.presentation.Ps1GeometryOptions(geometry.nextSnap(),geometry.affineAmount());
                    DescentConfig.save();b.setMessage(presentationSnapLabel());
                }).dimensions(left,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_vertex_snap.tip"))).build(),
                ButtonWidget.builder(presentationAffineLabel(),b->{
                    var geometry=DescentConfig.ps1Geometry;
                    DescentConfig.ps1Geometry=new com.terminaldetector.drmd.client.presentation.Ps1GeometryOptions(geometry.snapPixels(),geometry.nextAffine());
                    DescentConfig.save();b.setMessage(presentationAffineLabel());
                }).dimensions(right,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_affine.tip"))).build());

        y=addRow(y,ButtonWidget.builder(presentationFarFogLabel(),b->{
            DescentConfig.ps1FarFog=new com.terminaldetector.drmd.client.presentation.Ps1FarFogOptions(DescentConfig.ps1FarFog.nextDensity());
            DescentConfig.save();b.setMessage(presentationFarFogLabel());
        }).dimensions(left,y,310,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_far_fog.tip"))).build(),null);

        y=addRow(y,
                ButtonWidget.builder(presentationAssetsLabel(),b->{
                    DescentConfig.ps1Assets=DescentConfig.ps1Assets.next();DescentConfig.save();b.setMessage(presentationAssetsLabel());
                }).dimensions(left,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_assets.tip"))).build(),
                ButtonWidget.builder(presentationPacingLabel(),b->{
                    DescentConfig.ps1Pacing=new com.terminaldetector.drmd.client.presentation.Ps1FramePacingOptions(DescentConfig.ps1Pacing.nextFps());
                    DescentConfig.save();b.setMessage(presentationPacingLabel());
                }).dimensions(right,y,150,20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("options.drmd.ps1_pacing.tip"))).build());

		cubismButton = toggle(right, y, CUBISM_VIEW, DescentConfig.cubismFarView, value -> {
			DescentConfig.cubismFarView = value;
			DescentConfig.save();
		});
		cubismButton.setTooltip(Tooltip.of(Text.translatable(CUBISM_VIEW + ".tip")));
		refreshCubismButton();
		boolean planetary = client != null && com.terminaldetector.drmd.world.level.PlanetScale.of(client.world) != null;
		var sky = toggle(left, y, "options.drmd.level_sky", planetary || DescentConfig.levelSky, v -> {
					DescentConfig.levelSky = v;
					DescentConfig.save();
					refreshCubismButton();
				});
		sky.active = !planetary;
		y = addRow(y, sky, cubismButton);
        y = addRow(y, ButtonWidget.builder(Text.translatable(DescentConfig.moonShape.key()), button -> {
            DescentConfig.moonShape = DescentConfig.moonShape.next();
            DescentConfig.save();
            button.setMessage(Text.translatable(DescentConfig.moonShape.key()));
        }).dimensions(left, y, 310, 20).tooltip(Tooltip.of(Text.translatable("options.drmd.moon.tip"))).build(), null);
		stockHorizonButton = toggle(right, y, STOCK_HORIZON_WITH_DH, DescentConfig.planetFloorWithDistantHorizons, v -> {
			DescentConfig.planetFloorWithDistantHorizons = v;
			DescentConfig.save();
		});
		stockHorizonTooltip = null;
		refreshStockHorizonButton();
		y = addRow(y,
				toggle(left, y, "options.drmd.planet_floor", DescentConfig.planetFloor, v -> {
					DescentConfig.planetFloor = v;
					DescentConfig.save();
					refreshStockHorizonButton();
				}),
				stockHorizonButton);
		y = section(y, "options.drmd.settings.section.portals");
		y = addRow(y,
				toggle(left, y, "options.drmd.mirror_reflection", DescentConfig.mirrorReflection, v -> {
					DescentConfig.mirrorReflection = v;
					DescentConfig.save();
				}),
				toggle(right, y, "options.drmd.portal_see_through", DescentConfig.portalSeeThrough, v -> {
					DescentConfig.portalSeeThrough = v;
					DescentConfig.save();
				}));
		y = addRow(y,
				toggle(left, y, "options.drmd.camera_shake", DescentConfig.cameraShake, v -> {
					DescentConfig.cameraShake = v;
					DescentConfig.save();
				}),
				toggle(right, y, "options.drmd.fall_aftermath", DescentConfig.fallAftermath, v -> {
					DescentConfig.fallAftermath = v;
					DescentConfig.save();
				}));
		y = section(y, "options.drmd.settings.section.flight");
		y = addRow(y,
				new Slider(left, y, "options.drmd.look_gain",
						DescentConfig.lookGain, 0.25f, 3.0f, "%.2fx", 1f, v -> {
					DescentConfig.lookGain = v;
					DescentConfig.save();
				}),
				new Slider(right, y, "options.drmd.roll_rate",
						DescentConfig.rollRate, 40f, 400f, "%.0f°/s", 1f, v -> {
					DescentConfig.rollRate = v;
					DescentConfig.save();
				}));
		flightButton = ButtonWidget.builder(Text.empty(),
				button -> ClientPlayNetworking.send(new ModNetworking.ActionPayload("toggle")))
				.dimensions(left, y, panelWidth, 20).build();
		y = addRow(y, flightButton, null);
		y = section(y, "options.drmd.settings.section.tools");
		y += 6;
		y = addRow(y,
				ButtonWidget.builder(Text.translatable("options.drmd.export_diagnostics"), b -> {
					java.nio.file.Path written = com.terminaldetector.drmd.client.diag.DiagnosticsExport.write();
					b.setMessage(written == null
                            ? Text.translatable("options.drmd.diagnostics.failed")
                            : Text.translatable("options.drmd.diagnostics.saved", written.getFileName().toString()));
                    if (this.client != null && this.client.player != null) {
                        this.client.player.sendMessage(written == null
                                ? Text.translatable("options.drmd.diagnostics.failed")
                                : Text.translatable("options.drmd.diagnostics.saved", written.toString()), false);
                    }
				})
						.tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
								Text.translatable("options.drmd.export_diagnostics_hint")))
						.dimensions(left, y, 310, 20).build(), null);
		y += 6;
        giveShip = giveButton("options.drmd.give_ship", "creative_ship");
        giveKit = giveButton("options.drmd.give_kit", "creative_kit");
        y = addRow(y, giveShip, giveKit);
		y += 6;
		y = addRow(y,
				ButtonWidget.builder(Text.translatable("options.drmd.ship_customize"),
								b -> {
									if (this.client != null) {
										this.client.setScreen(new ShipCustomizeScreen(this));
									}
								})
						.tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
								Text.translatable("options.drmd.ship_customize.tip")))
						.dimensions(cx - 100, y, 200, 20).build(),
				null);
		y = addRow(y,
				ButtonWidget.builder(Text.translatable("screen.drmd.creative_tools"),
								b -> {
									if (this.client != null) {
										this.client.setScreen(new CreativeToolsScreen(this));
									}
								})
						.tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
								Text.translatable("options.drmd.creative_only")))
						.dimensions(cx - 100, y, 200, 20).build(),
				null);
		y = addRow(y,
				ButtonWidget.builder(Text.translatable("options.drmd.controls"),
								b -> {
									if (this.client != null) {
										this.client.setScreen(new net.minecraft.client.gui.screen.option.KeybindsScreen(
												this, this.client.options));
									}
								})
						.tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
								Text.translatable("options.drmd.controls.tip")))
						.dimensions(cx - 100, y, 200, 20).build(),
				null);

        contentHeight = y - contentTop;
        positionSettings();
        refreshGameplayButtons();
		addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.gui.done"), b -> close())
				.dimensions(cx - 100, this.height - 28, 200, 20).build());
	}

    private int addRow(int y,ClickableWidget a,ClickableWidget b) {
        int colWidth=singleColumn||b==null?panelWidth:(panelWidth-10)/2;
        if(a!=null) {
            a.setX(panelLeft); a.setY(y); a.setWidth(colWidth);
            settings.add(new SettingRow(addDrawableChild(a), y));
        }
        int secondY=singleColumn&&a!=null&&b!=null?y+ROW:y;
        if(b!=null) {
            b.setX(singleColumn?panelLeft:panelLeft+colWidth+10); b.setY(secondY); b.setWidth(colWidth);
            settings.add(new SettingRow(addDrawableChild(b), secondY));
        }
        return secondY+ROW;
    }

    private void positionSettings() {
        int visibleHeight = Math.max(ROW, viewBottom - contentTop);
        scroll = MathHelper.clamp(scroll, Math.min(0, visibleHeight - contentHeight), 0);
        for (var row : settings) {
            var widget = row.widget();
            int y = row.layoutY() + scroll;
            widget.setY(y);
            widget.visible = y >= contentTop && y + widget.getHeight() <= viewBottom;
            if (!widget.visible && getFocused() == widget) setFocused(null);
        }
    }

    private static ButtonWidget giveButton(String label, String action) {
        return ButtonWidget.builder(Text.translatable(label),
                button -> ClientPlayNetworking.send(new ModNetworking.ActionPayload(action)))
                .tooltip(Tooltip.of(Text.translatable("options.drmd.creative_only"))).build();
    }

    private void refreshGameplayButtons() {
        boolean connected = client != null && client.player != null && client.getNetworkHandler() != null
                && ClientPlayNetworking.canSend(ModNetworking.ActionPayload.ID);
        flightButton.active = connected;
        boolean enabled = DescentClientState.enabled;
        if (shownFlight == null || shownFlight != enabled) {
            flightButton.setMessage(Text.translatable("options.drmd.toggle_6dof",
                    Text.translatable(enabled ? "drmd.options.on" : "drmd.options.off")));
            shownFlight = enabled;
        }
        giveShip.active = giveKit.active = connected && client.player.isCreative();
    }

    private Text physicsLabel() {
        var profile=DescentClientState.physicsProfile;
        return Text.translatable("options.drmd.physics").append(": ").append(Text.translatable(profile==null?
            "options.drmd.physics.syncing":"options.drmd.physics."+profile.name().toLowerCase(java.util.Locale.ROOT)));
    }
    private Text presentationLabel(){return Text.translatable("options.drmd.presentation",Text.translatable("options.drmd.presentation."+DescentConfig.presentationProfile.name().toLowerCase(java.util.Locale.ROOT)));}
    private Text presentationSizeLabel(){return Text.translatable("options.drmd.presentation_size",DescentConfig.ps1SceneHeight);}
    private Text presentationPaletteLabel(){return Text.translatable("options.drmd.ps1_palette",DescentConfig.ps1ColorLevels==256?Text.translatable("options.drmd.ps1_palette.raw"):Text.translatable("options.drmd.ps1_palette.levels",DescentConfig.ps1ColorLevels));}
    private Text presentationSnapLabel(){return Text.translatable("options.drmd.ps1_vertex_snap",DescentConfig.ps1Geometry.snapPixels()==0?Text.translatable("drmd.options.off"):Float.toString(DescentConfig.ps1Geometry.snapPixels()));}
    private Text presentationAffineLabel(){return Text.translatable("options.drmd.ps1_affine",Math.round(DescentConfig.ps1Geometry.affineAmount()*100));}
    private Text presentationFarFogLabel(){return Text.translatable("options.drmd.ps1_far_fog",DescentConfig.ps1FarFog.density()==0?Text.translatable("drmd.options.off"):Float.toString(DescentConfig.ps1FarFog.density()));}
    private Text presentationAssetsLabel(){return Text.translatable("options.drmd.ps1_assets",Text.translatable("options.drmd.ps1_assets."+DescentConfig.ps1Assets.name().toLowerCase(java.util.Locale.ROOT)));}
    private Text presentationPacingLabel(){return Text.translatable("options.drmd.ps1_pacing",DescentConfig.ps1Pacing.fps()==0?Text.translatable("drmd.options.off"):Integer.toString(DescentConfig.ps1Pacing.fps()));}
    private Text presentationDitherLabel(){return Text.translatable("options.drmd.ps1_dither",Math.round(DescentConfig.ps1DitherStrength*100));}
    private void refreshPhysicsButton() {
        if (physicsButton == null) return;
        var profile = DescentClientState.physicsProfile;
        boolean permission = DescentClientState.physicsCanChange;
        if (shownPhysics == profile && shownPhysicsPermission != null && shownPhysicsPermission == permission) return;
        shownPhysics = profile;
        shownPhysicsPermission = permission;
        physicsButton.setMessage(physicsLabel());
        physicsButton.active=DescentClientState.physicsProfile!=null && DescentClientState.physicsCanChange;
        physicsButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable(
            DescentClientState.physicsCanChange?"options.drmd.physics.tip":"options.drmd.physics.locked")));
    }
    private boolean mayInspect() {
        return client.player == null || client.player.isCreative() || client.player.isSpectator();
    }

    private Text cutLabel() {
        String key = switch (DescentConfig.cutView) {
            case MATERIAL -> "material";
            case RELIEF -> "relief";
            case GHOST -> mayInspect() ? "ghost" : "locked";
        };
        return Text.translatable("options.drmd.cuts", Text.translatable("options.drmd.cuts." + key));
    }

    private Text voxelLabel() {
        String mode = DescentConfig.voxelMode.name().toLowerCase(java.util.Locale.ROOT);
        return Text.translatable("options.drmd.voxel_direct", Text.translatable("options.drmd.voxel_direct." + mode));
    }

    private void refreshDirect() {
        direct.setTooltip(Tooltip.of(Text.translatable("options.drmd.voxel_direct.tip")
                .append("\n").append(HybridTerrainModel.voxelStatus())));
        nextVoxelStatus = 10;
    }

    @Override
    public void tick() {
        if (direct != null && direct.isHovered() && --nextVoxelStatus <= 0) refreshDirect();
		super.tick();
        refreshGameplayButtons();
		refreshPhysicsButton();
		refreshStockHorizonButton();
		refreshCubismButton();
	}

	private void refreshCubismButton() {
		if (cubismButton == null) return;
		boolean available = client != null && EarthHalo.scaleOf(client.world) != null
				&& SkyContinuum.active(client.world) && !SkyContinuum.shaderPackActive();
		if (cubismButton.active == available) return;
		cubismButton.active = available;
		cubismButton.setMessage(!available && DescentConfig.cubismFarView
				? Text.translatable(CUBISM_VIEW + ".paused") : label(CUBISM_VIEW, DescentConfig.cubismFarView));
	}

	private void refreshStockHorizonButton() {
		if (stockHorizonButton == null) return;
		String tooltip = stockHorizonTooltipKey();
		if (tooltip.equals(stockHorizonTooltip)) return;
		stockHorizonTooltip = tooltip;
		stockHorizonButton.active = tooltip.equals(STOCK_HORIZON_WITH_DH + ".tip");
		stockHorizonButton.setTooltip(Tooltip.of(Text.translatable(tooltip)));
	}

	private String stockHorizonTooltipKey() {
		var world = client == null ? null : client.world;
		if (world == null || world.getRegistryKey() != World.OVERWORLD) return STOCK_HORIZON_WITH_DH + ".overworld";
		if (SkyContinuum.shaderPackActive()) return STOCK_HORIZON_WITH_DH + ".shaderpack";
		switch (CubicAvailability.backend(world)) {
			case NATIVE_CUBIC -> { return STOCK_HORIZON_WITH_DH + ".cubic"; }
			case UNSUPPORTED -> { return STOCK_HORIZON_WITH_DH + ".unsupported"; }
			case STOCK -> {}
		}
		if (!DescentConfig.hybridRender || !DescentConfig.planetFloor) return STOCK_HORIZON_WITH_DH + ".disabled";
		if (DistantHorizonsCompat.coverage(world) == DistantHorizonsCompat.Coverage.NONE) return STOCK_HORIZON_WITH_DH + ".no_dh";
		return STOCK_HORIZON_WITH_DH + ".tip";
	}

	private int section(int y, String key) {
		headings.add(new Heading(y, Text.translatable(key)));
		return y + SECTION;
	}

    private static ButtonWidget voxelLimit(String key, IntSupplier current, IntConsumer set, int... values) {
        return ButtonWidget.builder(Text.translatable(key, current.getAsInt()), button -> {
            int value = current.getAsInt();
            int next = values[0];
            for (int preset : values) {
                if (preset > value) {
                    next = preset;
                    break;
                }
            }
            set.accept(next);
            DescentConfig.save();
            button.setMessage(Text.translatable(key, next));
        }).tooltip(Tooltip.of(Text.translatable(key + ".tip"))).build();
    }

	private ButtonWidget toggle(int x, int y, String key, boolean initial,
								java.util.function.Consumer<Boolean> setter) {
		boolean[] state = {initial};
		return ButtonWidget.builder(label(key, state[0]), b -> {
					state[0] = !state[0];
					setter.accept(state[0]);
					b.setMessage(label(key, state[0]));
				})
				.tooltip(Tooltip.of(Text.translatable(I18n.hasTranslation(key + ".tip") ? key + ".tip" : key)))
                .dimensions(x, y, 150, 20).build();
	}

	private static Text label(String key, boolean on) {
		return Text.translatable(key).append(": ")
				.append(Text.translatable(on ? "drmd.options.on" : "drmd.options.off"));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseY < contentTop || mouseY > viewBottom) {
			return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
		}
		int before = scroll;
		scroll += Integer.signum((int) Math.signum(verticalAmount)) * ROW;
        positionSettings();
        if (scroll != before) return true;
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 12, 0x5FE08A);
		for(int i=0;i<hintLines.size();i++)
            context.drawTextWithShadow(textRenderer,hintLines.get(i),12,28+i*9,0x7A8A80);
		for (Heading heading : headings) {
			if (heading.y() + scroll >= contentTop && heading.y() + scroll + 9 <= viewBottom) {
				context.drawTextWithShadow(this.textRenderer, heading.text(), panelLeft,
						heading.y() + scroll, 0x91BFA1);
			}
		}
	}

	@Override
	public void close() {
		DescentConfig.save();
		if (this.client != null) this.client.setScreen(parent);
	}

	private static final class Slider extends SliderWidget {
		private final String key;
		private final float min;
		private final float max;
		private final String format;
		private final float displayScale;
		private final java.util.function.Consumer<Float> setter;

		Slider(int x, int y, String key, float value, float min, float max,
			   String format, float displayScale, java.util.function.Consumer<Float> setter) {
			super(x, y, 150, 20, Text.empty(), (value - min) / (max - min));
			this.key = key;
			this.min = min;
			this.max = max;
			this.format = format;
			this.displayScale = displayScale;
			this.setter = setter;
			updateMessage();
		}

		private float value() {
			return min + (float) this.value * (max - min);
		}

		@Override
		protected void updateMessage() {
			Text full=Text.translatable(key).append(": ").append(String.format(format,value()*displayScale));
            setMessage(full);
            setTooltip(Tooltip.of(I18n.hasTranslation(key + ".tip")
                    ? full.copy().append("\n").append(Text.translatable(key + ".tip")) : full));
		}

		@Override
		protected void applyValue() {
			setter.accept(value());
		}
	}
}
