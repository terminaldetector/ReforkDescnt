package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.input.GameModeShortcut;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Opens only for a hold. A tap never releases the mouse or interrupts the flight controls. */
public final class QuickGameModeScreen extends Screen {
    private static final String TITLE = "screen.drmd.quick_mode";
    private static final List<GameMode> MODES = List.of(GameMode.SURVIVAL, GameMode.CREATIVE,
            GameMode.ADVENTURE, GameMode.SPECTATOR);
    private static final int CELL = 48, GAP = 4;
    private final ItemStack[] icons = {new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.GRASS_BLOCK),
            new ItemStack(Items.MAP), new ItemStack(Items.ENDER_EYE)};
    private final KeyBinding binding;
    private final ClientPlayerEntity owner;
    private final GameMode current;
    private final Text hint;
    private int selected;

    private QuickGameModeScreen(KeyBinding binding, ClientPlayerEntity owner, GameMode current, GameMode target) {
        super(Text.translatable(TITLE));
        this.binding = binding;
        this.owner = owner;
        this.current = current;
        this.selected = MODES.indexOf(target);
        this.hint = binding.isPressed() ? Text.translatable(TITLE + ".hint", binding.getBoundKeyLocalizedText())
                : Text.translatable(TITLE + ".confirm");
    }

    public static void activate(MinecraftClient client, KeyBinding binding, GameModeShortcut.Action action, int number) {
        if (!allowed(client)) return;
        var manager = client.interactionManager;
        var current = manager.getCurrentGameMode();
        var target = action == GameModeShortcut.Action.DIRECT ? MODES.get(number - 1)
                : GameModeShortcut.target(current, manager.getPreviousGameMode());
        if (action == GameModeShortcut.Action.PICK)
            client.setScreen(new QuickGameModeScreen(binding, client.player, current, target));
        else if (target != current) request(client, target);
    }

    // Respect the server's advertised command tree, including delegated permissions on modded servers.
    private static boolean allowed(MinecraftClient client) {
        var network = client.getNetworkHandler();
        if (network == null || client.player == null || client.interactionManager == null) return false;
        if (network.getCommandDispatcher().getRoot().getChild("gamemode") != null) return true;
        client.player.sendMessage(Text.translatable(TITLE + ".denied"), true);
        return false;
    }

    private static void request(MinecraftClient client, GameMode mode) {
        // The server changes abilities, spectator state and previous mode through its vanilla path.
        client.getNetworkHandler().sendChatCommand("gamemode " + mode.getName());
    }

    private boolean valid() {
        return client.currentScreen == this && client.player == owner && owner.isAlive()
                && client.isWindowFocused() && client.interactionManager != null
                && client.interactionManager.getCurrentGameMode() == current;
    }

    private void apply() {
        if (client.currentScreen != this) return;
        var target = MODES.get(selected);
        if (valid() && target != current && allowed(client)) request(client, target);
        close();
    }

    @Override public boolean shouldPause() { return false; }

    @Override public void tick() {
        if (client.currentScreen == this && !valid()) close();
    }

    private int left() { return (width - MODES.size() * CELL) / 2; }
    private int top() { return height / 2 - 18; }

    private int at(double x, double y) {
        double dx = x - left();
        if (dx < 0 || dx >= CELL * MODES.size() || y < top() || y >= top() + 36) return -1;
        if (dx % CELL < GAP / 2 || dx % CELL >= CELL - GAP / 2) return -1;
        return (int) (dx / CELL);
    }

    @Override public void mouseMoved(double x, double y) {
        int slot = at(x, y);
        if (slot >= 0) selected = slot;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && at(x, y) >= 0) {
            selected = at(x, y);
            apply();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (!binding.matchesMouse(button)) return super.mouseReleased(x, y, button);
        apply();
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0) selected = Math.floorMod(selected + (vertical < 0 ? 1 : -1), MODES.size());
        return true;
    }

    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        if (!binding.matchesKey(key, scan)) return super.keyReleased(key, scan, modifiers);
        apply();
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (binding.matchesKey(key, scan)) return true;
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_4) {
            selected = key - GLFW.GLFW_KEY_1;
        } else if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
            selected = Math.floorMod(selected + (key == GLFW.GLFW_KEY_RIGHT ? 1 : -1), MODES.size());
        } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            apply();
        } else return super.keyPressed(key, scan, modifiers);
        return true;
    }

    @Override public void renderBackground(DrawContext ctx, int x, int y, float delta) {}

    @Override public void render(DrawContext ctx, int x, int y, float delta) {
        int mid = width / 2, top = top();
        int half = Math.min(width / 2 - 3, Math.max(110, textRenderer.getWidth(hint) / 2 + 10));
        ctx.fill(mid - half, top - 22, mid + half, top + 56, 0xe609151f);
        ctx.fill(mid - half, top - 22, mid + half, top - 21, 0xff60ddea);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable(TITLE + "." + MODES.get(selected).getName()),
                mid, top - 14, 0xfff6fbff);
        for (int i = 0; i < MODES.size(); i++) {
            int cx = left() + i * CELL + CELL / 2;
            int color = i == selected ? 0xffffb557 : 0xff517182;
            ctx.fill(cx - 22, top, cx + 22, top + 36, color);
            ctx.fill(cx - 21, top + 1, cx + 21, top + 35, i == selected ? 0xff56381d : 0xff152c3c);
            if (current == MODES.get(i)) ctx.fill(cx - 10, top + 34, cx + 10, top + 36, 0xff74ffff);
            ctx.drawItem(icons[i], cx - 8, top + 4);
            ctx.drawCenteredTextWithShadow(textRenderer, Integer.toString(i + 1), cx, top + 23,
                    i == selected ? color : 0xffb4d6e8);
        }
        ctx.drawCenteredTextWithShadow(textRenderer, hint, mid, top + 42, 0xffbed6df);
    }
}
