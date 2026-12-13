package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.world.level.WorldGenerationProfile.Mode;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile.Preset;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.CreateWorldScreen;
import net.minecraft.client.gui.screen.world.WorldCreator;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.WorldPreset;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Edits the parent creation session, including its registry-backed selected dimensions. */
public final class DrmdWorldGenScreen extends Screen {
    private static final TagKey<DimensionType> NATIVE_CUBIC = TagKey.of(RegistryKeys.DIMENSION_TYPE,
            Identifier.of("bettercubicchunks", "cubic"));
    private final CreateWorldScreen parent;
    private final WorldCreator creator;
    private Mode mode;
    private Preset ungravityPreset;
    private String seed;
    private boolean bonusChest;
    private boolean nativeAvailable;
    private CyclingButtonWidget<Preset> presetButton;
    private ButtonWidget apply;

    public DrmdWorldGenScreen(CreateWorldScreen parent) {
        super(Text.translatable("screen.drmd.world_profile.title"));
        this.parent = parent;
        creator = parent.getWorldCreator();
        var current = creator.getWorldType().preset();
        ungravityPreset = Preset.UNGRAVITY_CUBIC_MOON;
        mode = Mode.VANILLA;
        for (var option : Preset.values()) {
            if (option.mode() == Mode.UNGRAVITY && current != null && current.matchesKey(option.key())) {
                ungravityPreset = option;
                mode = option.mode();
                break;
            }
        }
        seed = creator.getSeed();
        bonusChest = creator.isBonusChestEnabled();
    }

    @Override protected void init() {
        int width = Math.min(290, this.width - 24);
        int left = (this.width - width) / 2;
        int top = Math.max(42, height / 2 - 80);
        List<Preset> nativePresets = new ArrayList<>();
        for (var option : Preset.values()) {
            if (option.mode() == Mode.UNGRAVITY && resolve(option).isPresent()) nativePresets.add(option);
        }
        var modes = nativePresets.isEmpty() ? List.of(Mode.VANILLA) : List.of(Mode.VANILLA, Mode.UNGRAVITY);
        nativeAvailable = !nativePresets.isEmpty();
        if (nativePresets.isEmpty()) mode = Mode.VANILLA;
        else if (!nativePresets.contains(ungravityPreset)) ungravityPreset = nativePresets.getFirst();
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
        var seedText = Text.translatable("selectWorld.enterSeed");
        var seedField = new TextFieldWidget(textRenderer, left, top + 50, width, 20, seedText);
        seedField.setMaxLength(Math.max(128, seed.length()));
        seedField.setPlaceholder(seedText);
        seedField.setText(seed);
        seedField.setChangedListener(value -> seed = value);
        addDrawableChild(seedField);
        addDrawableChild(CyclingButtonWidget.onOffBuilder(bonusChest).build(left, top + 75, width, 20,
                Text.translatable("selectWorld.bonusItems"), (button, value) -> bonusChest = value));
        apply = addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), button -> apply())
                .dimensions(left, height - 31, width / 2 - 3, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.cancel"), button -> close())
                .dimensions(left + width / 2 + 3, height - 31, width / 2 - 3, 20).build());
        updateControls();
    }

    private void updateControls() {
        presetButton.visible = mode == Mode.UNGRAVITY;
        apply.active = resolve(selected()).isPresent();
    }

    private Preset selected() { return mode == Mode.VANILLA ? Preset.VANILLA : ungravityPreset; }

    private Optional<RegistryEntry.Reference<WorldPreset>> resolve(Preset option) {
        var registry = creator.getGeneratorOptionsHolder().getCombinedRegistryManager().get(RegistryKeys.WORLD_PRESET);
        var entry = registry.getEntry(option.key());
        if (option.mode() == Mode.VANILLA) return entry;
        if (!PlatformLoader.getInstance().isModLoaded("bettercubicchunks")) return Optional.empty();
        return entry.filter(preset -> {
            var dimensions = preset.value().createDimensionsRegistryHolder().dimensions();
            var overworld = dimensions.get(DimensionOptions.OVERWORLD);
            return dimensions.size() == 1 && overworld != null
                    && overworld.dimensionTypeEntry().matchesKey(option.dimensionType())
                    && overworld.dimensionTypeEntry().isIn(NATIVE_CUBIC);
        });
    }

    private void apply() {
        resolve(selected()).ifPresent(entry -> {
            creator.setWorldType(new WorldCreator.WorldType(entry));
            creator.setSeed(seed);
            creator.setBonusChestEnabled(bonusChest);
            close();
        });
    }

    private static Text modeName(Mode mode) {
        return Text.translatable(mode == Mode.VANILLA ? "screen.drmd.world_profile.vanilla"
                : "screen.drmd.world_profile.ungravity");
    }

    private static Text presetName(Preset option) {
        var id = option.key().getValue();
        return Text.translatable("generator." + id.getNamespace() + "." + id.getPath());
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 15, 0xFFFFFF);
        var status = !apply.active ? "unavailable" : mode == Mode.UNGRAVITY ? "native_bounds"
                : nativeAvailable ? "vanilla_dimensions" : "requires_cubic";
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("screen.drmd.world_profile." + status),
                width / 2, 30, apply.active ? 0xBBBBBB : 0xFF9966);
    }

    @Override public void close() {
        if (client != null) client.setScreen(parent);
    }
}
