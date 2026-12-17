package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.update.SolRequirements;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.List;

/** Advisory only. Inspect the live profile once on the title screen and on manual request. */
public final class SolRequirementsScreen extends Screen {
    private static final String RELEASES = "https://github.com/terminaldetector/ReforkDescnt/releases";
    private static final int WHITE = 0xffeffaff, DIM = 0xffb6cace, AQUA = 0xff65e5d1, GOLD = 0xffffc478;
    private static boolean checked;
    private final Screen parent;
    private final List<SolRequirements.Entry> rows;
    private final boolean complete;
    private int left, top, span;

    public static void checkTitle(MinecraftClient client) {
        if (checked || client.world != null || client.getOverlay() != null
                || !(client.currentScreen instanceof TitleScreen title)) return;
        checked = true;
        var screen = new SolRequirementsScreen(title);
        if (!screen.complete) client.setScreen(screen);
    }

    public SolRequirementsScreen(Screen parent) {
        super(message("title"));
        this.parent = parent;
        var versions = new HashMap<String, String>();
        for (var mod : PlatformLoader.getInstance().getAllMods()) versions.put(mod.getModId(), mod.getVersion().toString());
        // A config file can have pending changes. Check the currently active block codec.
        String packing = roundTrips(524287) && roundTrips(-524288) ? "HUGE"
                : roundTrips(32767) && roundTrips(-32768) ? "TALL" : "VANILLA";
        rows = SolRequirements.inspect(versions, Runtime.version().feature(), packing);
        complete = rows.stream().allMatch(SolRequirements.Entry::matches);
    }

    private static boolean roundTrips(int height) {
        BlockPos pos = new BlockPos(1, height, -1);
        return pos.equals(BlockPos.fromLong(pos.asLong()));
    }

    private static Text message(String key) {
        return Text.translatable("drmd.profile." + key);
    }

    @Override protected void init() {
        span = Math.min(410, width - 20);
        left = (width - span) / 2;
        top = Math.max(5, (height - 222) / 2);
        int half = (span - 6) / 2;
        int y = Math.min(height - 24, top + 202);
        addDrawableChild(ButtonWidget.builder(message("releases"), ConfirmLinkScreen.opening(this, RELEASES, false))
                .dimensions(left, y, half, 20).build());
        addDrawableChild(ButtonWidget.builder(parent instanceof TitleScreen ? message("continue")
                        : Text.translatable("drmd.gui.back"), button -> close())
                .dimensions(left + span - half, y, half, 20).build());
    }

    @Override public void close() {
        client.setScreen(parent);
    }

    @Override public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int accent = complete ? AQUA : GOLD;
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, top, WHITE);
        ctx.drawCenteredTextWithShadow(textRenderer, message(complete ? "ready" : "warning"), width / 2, top + 15, accent);
        int expected = left + span * 39 / 100;
        int installed = left + span * 70 / 100;
        int y = top + 34;
        ctx.drawTextWithShadow(textRenderer, message("component"), left + 4, y, DIM);
        ctx.drawTextWithShadow(textRenderer, message("pack"), expected, y, DIM);
        ctx.drawTextWithShadow(textRenderer, message("loaded"), installed, y, DIM);
        y += 14;
        for (var row : rows) {
            int color = row.matches() ? AQUA : GOLD;
            ctx.fill(left, y - 3, left + span, y + 10, 0x95091420);
            ctx.fill(left, y - 3, left + 2, y + 10, color);
            ctx.drawTextWithShadow(textRenderer, message(row.id()), left + 5, y, WHITE);
            ctx.drawTextWithShadow(textRenderer, row.expected(), expected, y, DIM);
            String actual = row.actual() == null ? message("missing").getString() : row.actual();
            ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(actual, left + span - installed - 2),
                    installed, y, color);
            y += 15;
        }
        ctx.drawTextWrapped(textRenderer, message("guide"), left + 2, y + 2, span - 4, WHITE);
    }
}
