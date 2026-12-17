package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.update.SolInstaller;
import com.terminaldetector.drmd.client.update.SolUpdates;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.Locale;

/** The user independently requests a check, a download and a backed-up install. */
public final class SolUpdateScreen extends Screen {
    private static final String RELEASES = "https://github.com/terminaldetector/ReforkDescnt/releases";
    private enum Step { IDLE, CHECKING, CURRENT, FOUND, DOWNLOADING, VERIFIED, SCHEDULING, SCHEDULED, FAILED, BAD_FILE, MANUAL }
    private record State(Step step, SolUpdates.Release release) {}
    // Keep downloads and the installation lock alive when navigating between screens.
    private static volatile State state = new State(Step.IDLE, null);
    private final Screen parent;
    private final String version;
    private State shown;
    private int left, top, span;

    public SolUpdateScreen(Screen parent) {
        super(label("title"));
        this.parent = parent;
        version = PlatformLoader.getInstance().getModContainer("drmd").orElseThrow().version();
    }

    private static Text label(String key, Object... args) {
        return Text.translatable("drmd.updates." + key, args);
    }

    static ButtonWidget languageButton(MinecraftClient client, Runnable refresh) {
        return ButtonWidget.builder(Text.translatable("options.drmd.language",
                Text.translatable("options.drmd.language." + DescentConfig.language.code)), button -> {
            DescentConfig.language = DescentConfig.language.next();
            DescentConfig.save();
            // Rebuild translations and search indexes without a texture or world reload.
            client.getLanguageManager().reload(client.getResourceManager());
            refresh.run();
        }).tooltip(Tooltip.of(Text.translatable("options.drmd.language.tip"))).build();
    }

    @Override protected void init() {
        shown = state;
        span = Math.min(width - 22, 362);
        left = (width - span) / 2;
        top = Math.max(4, (height - 206) / 2);
        int half = (span - 6) / 2;
        var action = switch (shown.step) {
            case FOUND, DOWNLOADING -> "download";
            case VERIFIED, SCHEDULING, SCHEDULED -> "install";
            default -> "check";
        };
        var primary = addDrawableChild(ButtonWidget.builder(label(action), b -> advance())
                .dimensions(left, top + 112, span, 20).build());
        primary.active = switch (shown.step) {
            case CHECKING, DOWNLOADING, SCHEDULING, SCHEDULED -> false;
            default -> true;
        };
        addDrawableChild(ButtonWidget.builder(label("profile"), b -> client.setScreen(new SolRequirementsScreen(this)))
                .dimensions(left, top + 136, half, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.profile.releases"),
                        ConfirmLinkScreen.opening(this, RELEASES, false))
                .dimensions(left + half + 6, top + 136, half, 20).build());
        var language = languageButton(client, this::clearAndInit);
        language.setX(left);
        language.setY(top + 160);
        language.setWidth(span);
        addDrawableChild(language);
        addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.gui.back"), b -> close())
                .dimensions(left, top + 184, span, 20).build());
    }

    private void advance() {
        if (shown != state) return;
        var release = shown.release;
        Step work = switch (shown.step) {
            case FOUND -> Step.DOWNLOADING;
            case VERIFIED -> Step.SCHEDULING;
            default -> Step.CHECKING;
        };
        var loader = PlatformLoader.getInstance();
        var root = loader.getGameDir().toAbsolutePath().normalize();
        var installed = loader.getModContainer("drmd").orElseThrow().info().getOwningFile().getFile()
                .getFilePath().toAbsolutePath().normalize();
        String current = version;
        state = new State(work, release);
        clearAndInit();
        Thread.ofPlatform().daemon().name("Ungravity GitHub").start(() -> {
            try {
                if (work == Step.CHECKING) {
                    var found = SolUpdates.check(current);
                    state = new State(found.isPresent() ? Step.FOUND : Step.CURRENT, found.orElse(null));
                } else if (work == Step.DOWNLOADING) {
                    SolUpdates.download(root, release);
                    state = new State(Step.VERIFIED, release);
                } else {
                    SolInstaller.schedule(root, installed, release.staged(root), release.sha256());
                    state = new State(Step.SCHEDULED, release);
                }
            } catch (Exception error) {
                DescentMod.LOGGER.warn("Ungravity update step {} failed ({})", work, error.getClass().getSimpleName());
                state = new State(switch (work) {
                    case CHECKING -> Step.FAILED;
                    case DOWNLOADING -> Step.BAD_FILE;
                    default -> Step.MANUAL;
                }, release);
            }
        });
    }

    @Override public void tick() {
        if (shown != state) clearAndInit();
    }

    @Override public void close() { client.setScreen(parent); }

    @Override public void render(DrawContext ctx, int x, int y, float delta) {
        super.render(ctx, x, y, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, top, 0xff77e7ef);
        ctx.drawCenteredTextWithShadow(textRenderer, label("installed", version), width / 2, top + 16, 0xffe3edf7);
        ctx.fill(left, top + 32, left + span, top + 104, 0xd20c1b29);
        ctx.fill(left, top + 32, left + span, top + 33, 0xff61e3e8);
        int line = top + 41;
        if (shown.release != null) {
            ctx.drawCenteredTextWithShadow(textRenderer, label("new", shown.release.version()), width / 2, line, 0xffffc479);
            line += 14;
        }
        for (var text : textRenderer.wrapLines(label(shown.step.name().toLowerCase(Locale.ROOT)), span - 20)) {
            ctx.drawTextWithShadow(textRenderer, text, left + 10, line, 0xfff2f7fc);
            line += 10;
        }
    }
}
