package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.screen.BestiaryIndex.Category;
import com.terminaldetector.drmd.client.screen.BestiaryIndex.Entry;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.attribute.DefaultAttributeRegistry;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.util.List;

/** Inventory child, like the expedition journal. Browsing and posing are entirely local. */
public final class BestiaryScreen extends Screen {
    private static final int CYAN = 0xff68ebdc, GOLD = 0xffffc37e, WHITE = 0xffeaf7ff, DIM = 0xffaac7d5;
    private final InventoryScreen parent;
    private final ClientWorld source;
    private final BestiaryIndex index = new BestiaryIndex();
    private final Control[] tabs = new Control[Category.values().length];
    private Control[] rows;
    private BestiaryPreview preview;
    private boolean returning, dragging;
    private int left, right, top, bottom, split, viewTop, viewRight, viewBottom;
    private Text name, position, rules;
    private Paragraph behavior, habitat;
    private record Paragraph(Text text, List<OrderedText> lines, float scale) {}
    private List<Text> stats;

    public BestiaryScreen(InventoryScreen parent, ClientWorld source) {
        super(label("title"));
        this.parent = parent;
        this.source = source;
    }

    static Text label(String key, Object... args) { return Text.translatable("drmd.bestiary." + key, args); }

    @Override protected void init() {
        left = Math.max(6, (width - 512) / 2);
        top = Math.max(6, (height - 316) / 2);
        right = width - left;
        bottom = height - top;
        int inner = right - left - 14;
        split = left + 12 + Math.min(136, inner / 3);
        viewTop = top + 69;
        viewRight = right - 12 - Math.min(111, (right - split) * 2 / 5);
        viewBottom = bottom - 91;
        dragging = false;

        control(right - 67, top + 5, 60, 17, Text.translatable("drmd.map.back"), b -> close());
        for (var category : Category.values()) {
            int i = category.ordinal();
            int x = left + 7 + (inner + 2) * i / tabs.length;
            int end = left + 7 + (inner + 2) * (i + 1) / tabs.length;
            tabs[i] = control(x, top + 26, end - x - 2, 18, label(BestiaryIndex.categoryKey(category)), b -> {
                index.filter(category);
                refresh();
            });
        }
        int listWidth = split - left - 12;
        int available = bottom - top - 77;
        rows = new Control[Math.max(1, available / 18)];
        for (int i = 0; i < rows.length; i++) {
            int row = i;
            int y = top + 49 + available * i / rows.length;
            int next = top + 49 + available * (i + 1) / rows.length;
            rows[i] = control(left + 7, y, listWidth, next - y - 2, Text.empty(),
                    b -> select(index.first(rows.length) + row));
        }
        control(left + 7, bottom - 24, 21, 17, label("prev"), b -> select(index.selected() - 1)).arrow = "<";
        control(split - 26, bottom - 24, 21, 17, label("next"), b -> select(index.selected() + 1)).arrow = ">";
        refresh();
    }

    private void select(int row) {
        index.select(row);
        refresh();
    }

    private void refresh() {
        dragging = false;
        for (int i = 0; i < tabs.length; i++) tabs[i].selected = index.category().ordinal() == i;
        int start = index.first(rows.length);
        for (int i = 0; i < rows.length; i++) {
            var row = rows[i];
            row.active = row.visible = start + i < index.entries().size();
            if (row.visible) {
                row.selected = start + i == index.selected();
                row.setMessage(label("name." + index.entries().get(start + i).id()));
            }
        }
        Entry e = index.current();
        position = Text.literal((index.selected() + 1) + " / " + index.entries().size());
        name = label("name." + e.id());
        behavior = wrap(label("behavior." + e.id()));
        habitat = wrap(label("habitat." + e.id()));
        rules = label(switch (e.model()) {
            case FORM, BOSS_FORM -> "rules.form";
            case GOLEM -> "rules.golem";
            case KEEPER, REACTOR -> "rules.special";
            case SUPPORTER -> "rules.supporter";
            case PRIME_DRAGON, PRIME_WITHER -> "rules.prime";
            case UFO, CARRIER -> "rules.ufo";
            case SWIFT, STRIDER, ATLAS -> "rules.hangar";
            default -> "rules.ambient";
        });
        var item = e.creativeItem();
        if (item != null) {
            rules = Text.translatable("itemGroup.spawnEggs").append(" · ")
                    .append(Text.translatable("item.drmd." + item)).append("\n").append(rules);
        }
        preview = new BestiaryPreview(e, client.getEntityModelLoader());
        stats = e.category() == Category.HULLS ? preview.hullStats() : facts(e);
    }

    private static String number(double n) {
        return BigDecimal.valueOf(n).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static List<Text> facts(Entry e) {
        var type = e.type();
        if (e.walker() != null) {
            var t = e.walker();
            return List.of(label("hp", number(t.health)), label("size", number(t.width()), number(t.height())),
                    label("range", number(t.range)), label("charge", number(t.chargeSeconds)));
        }
        Text size = label("size", number(type.getWidth()), number(type.getHeight()));
        if (e.role() != null) {
            var role = e.role();
            return List.of(label("hp", number(role.hullHp)), size,
                    label("shield", number(role.shield)), label("armor", number(role.armor)));
        }
        var attributes = DefaultAttributeRegistry.get(type);
        double hp = e.model() == BestiaryIndex.Model.BOSS_FORM ? 80 : attributes.getValue(EntityAttributes.GENERIC_MAX_HEALTH);
        if (e.golem() != null) hp += e.golem().bonusHealth;
        return List.of(label("hp", number(hp)), size, label("follow", number(attributes.getValue(EntityAttributes.GENERIC_FOLLOW_RANGE))));
    }

    @Override public Text getNarratedTitle() {
        if (name == null) return title;
        var summary = title.copy().append(". ").append(name);
        for (Text stat : stats) summary.append(". ").append(stat);
        return summary.append(". ").append(behavior.text()).append(" ").append(habitat.text()).append(" ").append(rules);
    }

    private boolean valid() {
        return client.world == source && client.player != null && client.player.isAlive()
                && client.player.currentScreenHandler == parent.getScreenHandler();
    }
    @Override public boolean shouldPause() { return false; }
    @Override public void tick() { if (!valid()) client.setScreen(null); }
    @Override public void close() {
        returning = valid();
        client.setScreen(returning ? parent : null);
    }
    @Override public void removed() {
        if (!returning) parent.removed();
        super.removed();
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (client.options.inventoryKey.matchesKey(key, scan) || DescentKeybinds.customize.matchesKey(key, scan)) {
            close();
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_UP -> select(index.selected() - 1);
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_DOWN -> select(index.selected() + 1);
            case GLFW.GLFW_KEY_HOME -> select(0);
            case GLFW.GLFW_KEY_END -> select(index.entries().size() - 1);
            case GLFW.GLFW_KEY_PAGE_UP -> select(Math.max(index.selected() - rows.length, 0));
            case GLFW.GLFW_KEY_PAGE_DOWN -> select(Math.min(index.selected() + rows.length, index.entries().size() - 1));
            default -> { return super.keyPressed(key, scan, modifiers); }
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        select(index.selected() + (vertical < 0 ? 1 : -1));
        return true;
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        dragging = false;
        if (x >= split && x < viewRight && y >= viewTop && y < viewBottom) {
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
        if (dragging && button == 0) { dragging = false; return true; }
        return super.mouseReleased(x, y, button);
    }

    @Override public void renderBackground(DrawContext ctx, int mx, int my, float delta) {
        if (!valid()) return;
        ctx.fill(0, 0, width, height, 0xc1060f19);
        ctx.fill(left, top, right, bottom, 0xff0d1d29);
        ctx.drawBorder(left, top, right - left, bottom - top, 0xff315064);
        ctx.fill(left, top, left + 52, top + 2, CYAN);
        ctx.drawTextWithShadow(textRenderer, title, left + 9, top + 10, CYAN);
        center(ctx, label("hint"), left + 84, top + 10, right - left - 155, DIM);
        center(ctx, position, left + 29, bottom - 19, split - left - 56, WHITE);
        ctx.fill(split, top + 49, right - 7, viewTop, 0xff18364a);
        center(ctx, name, split + 5, top + 55, right - split - 17, WHITE);
        ctx.fill(split, viewTop, viewRight, viewBottom, 0xff07131f);
        for (int x = split + 12; x < viewRight; x += 16) ctx.fill(x, viewTop, x + 1, viewBottom, 0xff102635);
        for (int y = viewTop + 12; y < viewBottom; y += 16) ctx.fill(split, y, viewRight, y + 1, 0xff102635);
        ctx.fill(viewRight, viewTop, right - 7, viewBottom, 0xff112b39);
        int gap = Math.min(22, (viewBottom - viewTop) / stats.size());
        int y = (viewBottom + viewTop - (stats.size() - 1) * gap) / 2 - 4;
        for (int i = 0; i < stats.size(); i++) {
            center(ctx, stats.get(i), viewRight + 4, y, right - viewRight - 15, i == 0 ? CYAN : WHITE);
            y += gap;
        }
        paragraph(ctx, label("behavior"), behavior, viewBottom + 5, GOLD);
        paragraph(ctx, label("habitat"), habitat, viewBottom + 47, CYAN);
        preview.draw(ctx, split, viewTop, viewRight - split, viewBottom - viewTop);
    }

    @Override public void render(DrawContext ctx, int mx, int my, float delta) {
        if (!valid()) return;
        super.render(ctx, mx, my, delta);
        if (!dragging && mx >= split && mx < right - 7 && my >= viewBottom + 45 && my < bottom - 3)
            ctx.drawOrderedTooltip(textRenderer, textRenderer.wrapLines(rules, Math.min(244, width - 40)), mx, my);
    }

    private Paragraph wrap(Text value) {
        int w = right - split - 11;
        float scale = 1;
        List<OrderedText> lines = textRenderer.wrapLines(value, w);
        while (lines.size() * 10 * scale > 28 && scale > .55f) {
            scale -= .05f;
            lines = textRenderer.wrapLines(value, (int) (w / scale));
        }
        return new Paragraph(value, lines, scale);
    }

    private void paragraph(DrawContext ctx, Text heading, Paragraph value, int y, int accent) {
        ctx.drawTextWithShadow(textRenderer, heading, split + 2, y, accent);
        var m = ctx.getMatrices();
        m.push();
        m.translate(split + 2, y + 11, 0);
        m.scale(value.scale(), value.scale(), 1);
        for (int i = 0; i < value.lines().size(); i++)
            ctx.drawText(textRenderer, value.lines().get(i), 0, i * 10, WHITE, false);
        m.pop();
    }

    private void center(DrawContext ctx, Text text, int x, int y, int w, int color) {
        float scale = Math.min(1, w / (float) Math.max(1, textRenderer.getWidth(text)));
        var m = ctx.getMatrices();
        m.push();
        m.translate(x + w / 2f, y + (1 - scale) * 4, 0);
        m.scale(scale, scale, 1);
        ctx.drawCenteredTextWithShadow(textRenderer, text, 0, 0, color);
        m.pop();
    }

    private Control control(int x, int y, int w, int h, Text label, ButtonWidget.PressAction action) {
        return addDrawableChild(new Control(x, y, w, h, label, action));
    }

    private final class Control extends ButtonWidget {
        boolean selected;
        String arrow;
        Control(int x, int y, int w, int h, Text text, PressAction action) {
            super(x, y, w, h, text, action, DEFAULT_NARRATION_SUPPLIER);
            if (w == 21) setTooltip(Tooltip.of(text));
        }
        @Override protected void renderWidget(DrawContext ctx, int mx, int my, float delta) {
            int x = getX(), y = getY();
            ctx.fill(x, y, getRight(), getBottom(), selected ? 0xff104547 : 0xff183142);
            if (selected) ctx.fill(x, y, x + 2, getBottom(), CYAN);
            if (isSelected()) ctx.drawBorder(x, y, getWidth(), getHeight(), GOLD);
            center(ctx, arrow == null ? getMessage() : Text.literal(arrow), x + 4, y + (getHeight() - 8) / 2,
                    getWidth() - 8, isSelected() ? GOLD : selected ? CYAN : WHITE);
        }
    }
}
