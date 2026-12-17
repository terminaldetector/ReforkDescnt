package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity.Cell;
import com.terminaldetector.drmd.world.contraption.mech.MechPlans;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;

/** Main-hand creative hangar. Selection and rotation are local; all world actions go through the server. */
public final class MechHangarScreen extends Screen {
    private static final int CYAN = 0xff65f0df, GOLD = 0xffffbd67, LABEL = 0xffadccd8;
    private final MechHangarPreview preview = new MechHangarPreview();
    private final Control[] plans = new Control[6];
    private Control material, module, save, launch;
    private ItemStack held;
    private int left, top, panelWidth, bottom, column, viewLeft, viewTop, viewRight, viewBottom;
    private int model, head, blockCount;
    private boolean create, follow = true, dragging, missingMount;
    private Text problem;

    public MechHangarScreen() {
        super(label("title"));
        preview.reset();
    }

    private static Text label(String key, Object... args) {
        return Text.translatable("screen.drmd.mech_hangar." + key, args);
    }

    private boolean custom() { return model >= 3; }

    @Override protected void init() {
        if (client.player == null) return;
        if (held == null) held = client.player.getMainHandStack().copy();
        dragging = false;
        panelWidth = Math.min(width - 12, 474);
        int panelHeight = Math.min(height - 12, 322);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        bottom = top + panelHeight;
        column = (panelWidth - 24) / 3;
        int side = Math.min(112, column - 6);
        viewLeft = left + 14 + side;
        viewRight = left + panelWidth - 8;
        viewTop = top + 27;
        viewBottom = bottom - 80;

        var exit = control(viewRight - 20, top + 5, 20, 17, Text.literal("×"), b -> close());
        exit.setTooltip(Tooltip.of(Text.translatable("drmd.gui.done")));
        int row = (viewBottom - viewTop - 4) / 6;
        for (int i = 0; i < plans.length; i++) {
            int index = i;
            var text = i < 3 ? label("model." + i) : label("slot", i - 2);
            var tab = control(left + 8, viewTop + row * i + (i < 3 ? 0 : 6), side, row - 2, text, b -> {
                model = index;
                refresh();
            });
            tab.setTooltip(Tooltip.of(i < 3 ? label("role." + i) : label("slot.hint")));
            tab.occupied = i >= 3 && MechPlans.occupied(held, i);
            plans[i] = tab;
        }

        int settingsY = bottom - 61;
        material = control(col(0), settingsY, column, 19, Text.empty(), b -> {
            create = !create;
            refresh();
        });
        module = control(col(1), settingsY, column, 19, Text.empty(), b -> {
            head = (head + 1) % 3;
            refresh();
        });
        module.setTooltip(Tooltip.of(label("module.hint")));
        var behavior = control(col(2), settingsY, column, 19, mode(), b -> {
            follow = !follow;
            b.setMessage(mode());
        });
        behavior.setTooltip(Tooltip.of(label("mode.hint")));

        save = control(col(0), bottom - 30, column, 21, label("save"), b -> savePlan());
        save.setTooltip(Tooltip.of(label("save.hint")));
        var order = control(col(1), bottom - 30, column, 21, label("order"), b -> command("follow " + follow));
        order.setTooltip(Tooltip.of(label("order.hint")));
        launch = control(col(2), bottom - 30, column, 21, label("launch"), b ->
                command("launch " + model + " " + (!custom() && create) + " " + head + " " + follow));
        launch.marked = true;
        launch.setTooltip(Tooltip.of(label("launch.hint")));
        refresh();
    }

    private int col(int i) { return left + 8 + (column + 4) * i; }
    private Text mode() { return label(follow ? "follow" : "hold"); }

    private void refresh() {
        for (int i = 0; i < plans.length; i++) plans[i].marked = i == model;
        material.active = !custom();
        material.setMessage(custom() ? label("saved") : Text.literal(create ? "Create" : "Ungravity"));
        material.setTooltip(Tooltip.of(label(custom() ? "saved.hint" : "material.hint")));
        module.setMessage(label("module." + head));
        save.active = custom();

        var cells = new ArrayList<Cell>();
        problem = null;
        missingMount = false;
        if (custom() && !plans[model].occupied) {
            problem = label("empty");
        } else {
            try {
                var hull = MechPlans.cells(held, model, !custom() && create);
                if (hull.isEmpty()) {
                    problem = label("invalid");
                } else {
                    cells.addAll(hull);
                    if (head != 0) {
                        var accessory = MechPlans.head(hull, head);
                        missingMount = accessory.isEmpty();
                        cells.addAll(accessory);
                    }
                }
            } catch (IllegalArgumentException | IllegalStateException unavailable) {
                cells.clear();
                problem = label(!custom() && create ? "no_create" : "invalid");
            }
        }
        blockCount = cells.size();
        preview.setCells(cells);
        launch.active = problem == null && !missingMount;
        module.active = problem == null;
    }

    private void savePlan() {
        if (!custom()) return;
        int slot = model;
        if (!plans[slot].occupied) {
            command("save " + slot);
            return;
        }
        var confirm = new ConfirmScreen(yes -> {
            if (yes) command("save " + slot);
            else client.setScreen(this);
        }, label("replace", slot - 2), label("replace.hint"));
        client.setScreen(confirm);
    }

    private boolean stillHolding() {
        return client.player != null && client.player.isAlive() && client.player.getAbilities().creativeMode
                && held != null && !held.isEmpty()
                && ItemStack.areItemsAndComponentsEqual(held, client.player.getMainHandStack());
    }

    @Override public void tick() {
        if (!stillHolding()) close();
    }

    private void command(String args) {
        if (stillHolding() && client.getNetworkHandler() != null)
            client.getNetworkHandler().sendChatCommand("d6mech " + args);
        close();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        // Right-click reset or a button press ends any previous preview gesture.
        dragging = false;
        if (blockCount > 0 && x >= viewLeft && x < viewRight && y >= viewTop && y < viewBottom) {
            if (button == 1) { preview.reset(); return true; }
            if (button == 0) { dragging = true; return true; }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!dragging || button != 0) return super.mouseDragged(x, y, button, dx, dy);
        preview.rotate(dx, dy);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && dragging) { dragging = false; return true; }
        return super.mouseReleased(x, y, button);
    }

    @Override public void removed() {
        dragging = false;
        super.removed();
    }

    @Override public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        if (client.player == null || held == null) return;
        int right = left + panelWidth;
        ctx.fill(0, 0, width, height, 0x98030c14);
        ctx.fill(left, top, right, bottom, 0xff09151f);
        ctx.drawBorder(left, top, panelWidth, bottom - top, 0xff315363);
        ctx.fill(left, top, left + 50, top + 2, GOLD);
        ctx.fill(left + 52, top, left + 63, top + 2, CYAN);
        ctx.drawTextWithShadow(textRenderer, title, left + 9, top + 10, CYAN);
        ctx.fill(left + 8, bottom - 37, right - 8, bottom - 36, 0xff264455);
        drawPreview(ctx);
        ctx.drawCenteredTextWithShadow(textRenderer, label("material"), col(0) + column / 2, bottom - 73, LABEL);
        ctx.drawCenteredTextWithShadow(textRenderer, label("module"), col(1) + column / 2, bottom - 73, LABEL);
        ctx.drawCenteredTextWithShadow(textRenderer, label("mode"), col(2) + column / 2, bottom - 73, LABEL);
    }

    private void drawPreview(DrawContext ctx) {
        int w = viewRight - viewLeft, h = viewBottom - viewTop;
        int cx = viewLeft + w / 2, cy = viewTop + h / 2;
        ctx.fillGradient(viewLeft, viewTop, viewRight, viewBottom, 0xff102939, 0xff07121b);
        for (int x = viewLeft + (cx - viewLeft) % 14; x < viewRight; x += 14)
            ctx.fill(x, viewTop, x + 1, viewBottom, 0x162a96ad);
        for (int y = viewTop + (cy - viewTop) % 14; y < viewBottom; y += 14)
            ctx.fill(viewLeft, y, viewRight, y + 1, 0x162a96ad);
        ctx.drawBorder(viewLeft, viewTop, w, h, 0xff24536a);
        ctx.drawTextWithShadow(textRenderer, label("role." + Math.min(model, 3)), viewLeft + 6, viewTop + 5, GOLD);
        if (problem != null) {
            var lines = textRenderer.wrapLines(problem, w - 24);
            int y = cy - lines.size() * 6;
            for (var line : lines) {
                ctx.drawCenteredTextWithShadow(textRenderer, line, cx, y, LABEL);
                y += 12;
            }
            return;
        }
        var count = label("count", blockCount);
        ctx.drawTextWithShadow(textRenderer, count, viewRight - 6 - textRenderer.getWidth(count), viewTop + 5, CYAN);
        preview.draw(ctx, client.getBlockRenderManager(), viewLeft + 3, viewTop + 15, w - 6, h - 30);
        var help = label(missingMount ? "no_mount" : "orbit");
        ctx.drawCenteredTextWithShadow(textRenderer, help, cx, viewBottom - 12, missingMount ? GOLD : LABEL);
    }

    private Control control(int x, int y, int w, int h, Text name, ButtonWidget.PressAction action) {
        return addDrawableChild(new Control(x, y, w, h, name, action));
    }

    private final class Control extends ButtonWidget {
        boolean marked, occupied;

        Control(int x, int y, int w, int h, Text name, PressAction action) {
            super(x, y, w, h, name, action, DEFAULT_NARRATION_SUPPLIER);
        }

        @Override protected void renderWidget(DrawContext ctx, int mx, int my, float delta) {
            int text = !active ? 0xff758796 : isSelected() ? GOLD : marked ? CYAN : 0xffd3e7ef;
            int x = getX(), y = getY();
            ctx.fill(x, y, getRight(), getBottom(), !active ? 0xff101e29 : marked ? 0xff104547 : 0xff183142);
            if (marked && active) ctx.fill(x, y, x + 2, getBottom(), CYAN);
            if (occupied) ctx.fill(getRight() - 6, y + 3, getRight() - 3, y + 6, CYAN);
            if (isSelected() && active) ctx.drawBorder(x, y, getWidth(), getHeight(), GOLD);
            drawScrollableText(ctx, textRenderer, getMessage(), x + 4, y, getRight() - 4, getBottom(), text);
        }
    }
}
