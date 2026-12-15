package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.BestiarySpawns;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile.Mode;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile.Preset;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.CreateWorldScreen;
import net.minecraft.client.gui.screen.world.WorldCreator;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CheckboxWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.WorldPreset;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;
import com.terminaldetector.drmd.world.level.PlanetCoast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Edits the parent creation session, including its registry-backed selected dimensions. */
public final class DrmdWorldGenScreen extends Screen {
    private static final TagKey<DimensionType> NATIVE_CUBIC = TagKey.of(RegistryKeys.DIMENSION_TYPE,
            Identifier.of("bettercubicchunks", "cubic"));
    private final CreateWorldScreen parent;
    private final WorldCreator creator;
    private final boolean originalVanilla;
    private final boolean originalLegacy;
    private Mode mode = Mode.VANILLA;
    private Preset ungravityPreset = Preset.UNGRAVITY_CONTINUUM;
    // Empty identifies the original Continuum key, including a world reopened on a HUGE client.
    private Optional<PlanetScale> scale = Optional.of(PlanetScale.REALISM);
    private String seed;
    private boolean bonusChest, bestiary;
    private CheckboxWidget bestiaryBox;
    private boolean nativeAvailable;
    private CyclingButtonWidget<Preset> presetButton;
    private CyclingButtonWidget<Optional<PlanetScale>> scaleButton;
    private CyclingButtonWidget<Boolean> chestButton;
    private TextFieldWidget seedField;
    private ButtonWidget apply;
    private ButtonWidget cancel, preview;
    private int top;
    private List<OrderedText> status;
    private Text earth, moon;

    public DrmdWorldGenScreen(CreateWorldScreen parent) {
        super(Text.translatable("screen.drmd.world_profile.title"));
        this.parent = parent;
        creator = parent.getWorldCreator();
        var current = creator.getWorldType().preset();
        if (current != null) {
            for (var option : Preset.values()) {
                if (option.mode() == Mode.UNGRAVITY && current.matchesKey(option.key())) {
                    ungravityPreset = option;
                    mode = option.mode();
                    if (option == Preset.UNGRAVITY_CONTINUUM) scale = Optional.empty();
                    break;
                }
            }
            for (var variant : PlanetScale.values()) {
                if (current.matchesKey(variant.key())) {
                    mode = Mode.UNGRAVITY;
                    ungravityPreset = Preset.UNGRAVITY_CONTINUUM;
                    scale = Optional.of(variant);
                    break;
                }
            }
        }
        originalVanilla = mode == Mode.VANILLA;
        originalLegacy = scale.isEmpty();
        seed = creator.getSeed();
        bonusChest = creator.isBonusChestEnabled();
        bestiary = creator.getGameRules().getBoolean(BestiarySpawns.RULE);
    }

    @Override protected void init() {
        int width = Math.min(290, this.width - 24);
        int left = (this.width - width) / 2;
        top = Math.max(42, (height - 190) / 2);
        var scales = new ArrayList<Optional<PlanetScale>>();
        for (var variant : PlanetScale.values()) {
            if (resolveScale(variant).isPresent()) scales.add(Optional.of(variant));
        }
        if ((originalLegacy || scales.isEmpty()) && resolve(Preset.UNGRAVITY_CONTINUUM).isPresent())
            scales.add(Optional.empty());

        List<Preset> nativePresets = new ArrayList<>();
        for (var option : Preset.values()) {
            if (option.mode() != Mode.UNGRAVITY) continue;
            if (option == Preset.UNGRAVITY_CONTINUUM ? !scales.isEmpty() : resolve(option).isPresent())
                nativePresets.add(option);
        }
        nativeAvailable = !nativePresets.isEmpty();
        // A missing data pack must never silently change an already selected generator.
        if (mode == Mode.UNGRAVITY && !nativePresets.contains(ungravityPreset)) nativePresets.add(ungravityPreset);
        if (mode == Mode.UNGRAVITY && ungravityPreset == Preset.UNGRAVITY_CONTINUUM && !scales.contains(scale))
            scales.add(scale);
        if (!scales.isEmpty() && !scales.contains(scale)) scale = scales.getFirst();
        if (!nativePresets.isEmpty() && !nativePresets.contains(ungravityPreset)) ungravityPreset = nativePresets.getFirst();
        var modes = nativePresets.isEmpty() ? List.of(Mode.VANILLA) : List.of(Mode.VANILLA, Mode.UNGRAVITY);
        var modeButton = addDrawableChild(CyclingButtonWidget.builder(DrmdWorldGenScreen::modeName)
                .values(modes).initially(mode).build(left, top, width, 20,
                        Text.translatable("screen.drmd.world_profile.mode"), (button, value) -> {
                            mode = value;
                            updateControls();
                        }));
        modeButton.active = modes.size() > 1;
        var presets = nativePresets.isEmpty() ? List.of(ungravityPreset) : nativePresets;
        presetButton = addDrawableChild(CyclingButtonWidget.builder(DrmdWorldGenScreen::presetName)
                .values(presets).initially(ungravityPreset).build(left, top + 24, width, 20,
                        Text.translatable("screen.drmd.world_profile.preset"), (button, value) -> {
                            ungravityPreset = value;
                            updateControls();
                        }));
        presetButton.active = presets.size() > 1;
        scaleButton = addDrawableChild(CyclingButtonWidget.builder(DrmdWorldGenScreen::scaleName)
                .values(scales.isEmpty() ? List.of(scale) : scales).initially(scale)
                .tooltip(value -> Tooltip.of(Text.translatable("screen.drmd.world_profile.scale_hint")))
                .build(left, top + 48, width, 20, Text.translatable("screen.drmd.world_profile.scale"),
                        (button, value) -> {
                            scale = value;
                            updateControls();
                        }));
        scaleButton.active = scales.size() > 1;
        var seedText = Text.translatable("selectWorld.enterSeed");
        seedField = new TextFieldWidget(textRenderer, left, top, width, 20, seedText);
        seedField.setMaxLength(Math.max(128, seed.length()));
        seedField.setPlaceholder(seedText);
        seedField.setText(seed);
        seedField.setChangedListener(value -> seed = value);
        addDrawableChild(seedField);
        chestButton = addDrawableChild(CyclingButtonWidget.onOffBuilder(bonusChest).build(left, top, width, 20,
                Text.translatable("selectWorld.bonusItems"), (button, value) -> bonusChest = value));
        bestiaryBox = addDrawableChild(CheckboxWidget.builder(Text.translatable("gamerule.drmdBestiary"), textRenderer)
                .pos(left, top).maxWidth(width).checked(bestiary)
                .tooltip(Tooltip.of(Text.translatable("gamerule.drmdBestiary.description")))
                .callback((box, value) -> bestiary = value).build());
        preview = addDrawableChild(ButtonWidget.builder(PlanetSurveyScreen.label("open"), b->preview())
                .dimensions(left+width/2+3,top,width/2-3,20).build());
        apply = addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), button -> apply())
                .dimensions(left, top, width / 2 - 3, 20).build());
        cancel = addDrawableChild(ButtonWidget.builder(Text.translatable("gui.cancel"), button -> close())
                .dimensions(left + width / 2 + 3, top, width / 2 - 3, 20).build());
        updateControls();
    }

    private void updateControls() {
        presetButton.visible = mode == Mode.UNGRAVITY;
        scaleButton.visible = presetButton.visible && ungravityPreset == Preset.UNGRAVITY_CONTINUUM
                && (scaleButton.active || scale.isPresent());
        boolean dimensions = scaleButton.visible && scale.isPresent();
        if (dimensions) {
            var value = scale.orElseThrow();
            earth = Text.translatable("screen.drmd.world_profile.earth", blocks(value.earthDiameter()), blocks(value.earthRadius()));
            moon = Text.translatable("screen.drmd.world_profile.moon", blocks(value.moonEdge()));
        }
        int seedY = top + 26;
        if (presetButton.visible) seedY += 24;
        if (scaleButton.visible) seedY += 24;
        if (dimensions) seedY += 24;
        seedField.setY(seedY);
        preview.visible = dimensions;
        preview.setY(seedY+24);
        chestButton.setWidth(dimensions ? preview.getWidth() : seedField.getWidth());
        chestButton.setY(seedY + 24);
        bestiaryBox.setY(seedY + 48);
        apply.setY(seedY + 72);
        cancel.setY(seedY + 72);
        apply.active = keepParentType() || selected().isPresent();
        preview.active = apply.active;
        String key;
        if (!apply.active) key = "unavailable";
        else if (mode == Mode.UNGRAVITY) key = dimensions ? "planet_bounds" :
                ungravityPreset == Preset.UNGRAVITY_CONTINUUM || ungravityPreset == Preset.UNGRAVITY_CUBIC_MOON
                        ? "belt_bounds" : "native_bounds";
        else if (!nativeAvailable) key = "requires_cubic";
        else key = keepParentType() ? "keep_type" : "vanilla_dimensions";
        status = textRenderer.wrapLines(Text.translatable("screen.drmd.world_profile." + key), width - 16);
    }

    private static String blocks(int count) {
        return String.format(Locale.ROOT, "%,d", count).replace(',', ' ');
    }

    private boolean keepParentType() {
        return originalVanilla && mode == Mode.VANILLA;
    }

    private Optional<RegistryEntry.Reference<WorldPreset>> selected() {
        if (mode == Mode.VANILLA) return resolve(Preset.VANILLA);
        if (ungravityPreset == Preset.UNGRAVITY_CONTINUUM && scale.isPresent()) return resolveScale(scale.get());
        return resolve(ungravityPreset);
    }

    private Optional<RegistryEntry.Reference<WorldPreset>> resolveScale(PlanetScale value) {
        if (!ContinuumAltitudeProfile.canAddressCubicMoon()) return Optional.empty();
        return resolve(value.key(), value.dimensionType(), true);
    }

    private Optional<RegistryEntry.Reference<WorldPreset>> resolve(Preset option) {
        return resolve(option.key(), option.dimensionType(), option.mode() == Mode.UNGRAVITY);
    }

    private Optional<RegistryEntry.Reference<WorldPreset>> resolve(RegistryKey<WorldPreset> key,
            RegistryKey<DimensionType> dimension, boolean cubic) {
        var registry = creator.getGeneratorOptionsHolder().getCombinedRegistryManager().get(RegistryKeys.WORLD_PRESET);
        var entry = registry.getEntry(key);
        if (!cubic) return entry;
        if (!PlatformLoader.getInstance().isModLoaded("bettercubicchunks")) return Optional.empty();
        return entry.filter(preset -> {
            var dimensions = preset.value().createDimensionsRegistryHolder().dimensions();
            var overworld = dimensions.get(DimensionOptions.OVERWORLD);
            return dimensions.size() == 1 && overworld != null
                    && overworld.dimensionTypeEntry().matchesKey(dimension)
                    && overworld.dimensionTypeEntry().isIn(NATIVE_CUBIC);
        });
    }

    private void preview() {
        var entry=selected();
        if (entry.isEmpty() || scale.isEmpty()) return;
        var overworld=entry.get().value().createDimensionsRegistryHolder().dimensions().get(DimensionOptions.OVERWORLD);
        if (overworld==null || !(overworld.chunkGenerator() instanceof NoiseChunkGenerator generator)) {
            status = textRenderer.wrapLines(PlanetSurveyScreen.label("unsupported"), width-16);
            return;
        }
        long actual=GeneratorOptions.parseSeed(seed).orElseGet(GeneratorOptions::getRandomSeed);
        // A blank seed is sampled only once. Cancelling still leaves the parent session untouched.
        if (seed.isBlank()) seedField.setText(Long.toString(actual));
        try {
            var registry=creator.getGeneratorOptionsHolder().getCombinedRegistryManager();
            var config=NoiseConfig.create(generator.getSettings().value(),
                    registry.get(RegistryKeys.NOISE_PARAMETERS).getReadOnlyWrapper(),actual);
            client.setScreen(new PlanetSurveyScreen(this,scale.get(),actual,PlanetCoast.seed(config),
                    bonusChest,creator.shouldGenerateStructures()));
        } catch (RuntimeException failure) {
            com.terminaldetector.drmd.DescentMod.LOGGER.warn("Planet survey unavailable",failure);
            status = textRenderer.wrapLines(PlanetSurveyScreen.label("unsupported"),width-16);
        }
    }

    private void apply() {
        if (!keepParentType()) {
            var entry = selected();
            if (entry.isEmpty()) return;
            var current = creator.getWorldType().preset();
            if (current == null || !current.matchesKey(entry.get().registryKey()))
                creator.setWorldType(new WorldCreator.WorldType(entry.get()));
        }
        if (!seed.equals(creator.getSeed())) creator.setSeed(seed);
        if (bonusChest != creator.isBonusChestEnabled()) creator.setBonusChestEnabled(bonusChest);
        if (bestiary != creator.getGameRules().getBoolean(BestiarySpawns.RULE)) {
            var rules = creator.getGameRules().copy();
            rules.get(BestiarySpawns.RULE).set(bestiary, null);
            creator.setGameRules(rules);
        }
        close();
    }

    private static Text modeName(Mode mode) {
        return Text.translatable(mode == Mode.VANILLA ? "screen.drmd.world_profile.vanilla"
                : "screen.drmd.world_profile.ungravity");
    }

    private static Text presetName(Preset option) {
        if (option == Preset.UNGRAVITY_CONTINUUM) return Text.translatable("screen.drmd.world_profile.continuum");
        var id = option.key().getValue();
        return Text.translatable("generator." + id.getNamespace() + "." + id.getPath());
    }

    private static Text scaleName(Optional<PlanetScale> variant) {
        return Text.translatable("screen.drmd.world_profile.scale." + variant.map(PlanetScale::id).orElse("legacy"));
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, top - 33, 0xFFFFFF);
        int y = top - 20;
        for (var line : status) {
            context.drawCenteredTextWithShadow(textRenderer, line, width / 2, y, apply.active ? 0xBBBBBB : 0xFF9966);
            y += textRenderer.fontHeight;
        }
        if (scaleButton.visible && scale.isPresent()) {
            context.drawCenteredTextWithShadow(textRenderer, earth, width / 2, top + 73, 0xAADDFF);
            context.drawCenteredTextWithShadow(textRenderer, moon, width / 2, top + 85, 0xDDDDDD);
        }
    }

    @Override public void close() {
        if (client != null) client.setScreen(parent);
    }
}
