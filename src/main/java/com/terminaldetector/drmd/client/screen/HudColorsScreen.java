package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.hud.FlightPalette;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.regex.Pattern;

/** Edit a local copy, including incomplete fields across window resizes. Only Done commits it. */
public final class HudColorsScreen extends Screen {
    private static final String[] CHANNELS = {"primary", "secondary", "text", "alert"};
    private static final Pattern HEX = Pattern.compile("#?[0-9A-Fa-f]{6}");
    private static final int INK = 0xffe3edf6, MUTED = 0xffb0c5d8, ERROR = 0xffff8175;
    private final Screen parent;
    private final int[] colors = {DescentConfig.hudPrimary, DescentConfig.hudSecondary,
            DescentConfig.hudText, DescentConfig.hudAlert};
    private final String[] draft = new String[CHANNELS.length];
    private final TextFieldWidget[] fields = new TextFieldWidget[CHANNELS.length];
    private final boolean[] valid = new boolean[CHANNELS.length];
    private final ButtonWidget[] presets = new ButtonWidget[FlightPalette.presetCount()];
    private ButtonWidget done;
    private int left, top, panelWidth, previewHeight, activePreset;

    public HudColorsScreen(Screen parent) {
        super(Text.translatable("options.drmd.hud_colors"));
        this.parent = parent;
        for (int i=0; i<draft.length; i++) draft[i] = DescentConfig.rgbHex(colors[i]);
    }

    private static Text label(String suffix) {
        return Text.translatable("hud.drmd.colors." + suffix);
    }

    @Override protected void init() {
        panelWidth = Math.min(width - 20, 404);
        left = (width - panelWidth) / 2;
        int column = (panelWidth - 10) / 2;
        int rows = (presets.length + 1) / 2;
        int fixedHeight = 123 + rows * 20;
        previewHeight = Math.clamp(height - fixedHeight - 12, 40, 76);
        top = (height - fixedHeight - previewHeight) / 2;
        int y = top + 18 + previewHeight;
        for (int i=0; i<presets.length; i++) {
            int index = i;
            presets[i] = addDrawableChild(ButtonWidget.builder(Text.translatable(FlightPalette.presetKey(i)), b -> preset(index))
                    .dimensions(left + (i%2)*(column+10), y + (i/2)*20, column, 18).build());
        }
        y += rows * 20 + 14;
        for (int i=0; i<fields.length; i++) {
            int channel = i;
            var field = new TextFieldWidget(textRenderer, left + (i%2)*(column+10) + 23,
                    y + (i/2)*33, column - 23, 18, label(CHANNELS[i]));
            // Do not truncate an invalid paste to six characters and accept a different colour.
            field.setMaxLength(32);
            field.setText(draft[i]);
            field.setChangedListener(value -> {
                draft[channel] = value;
                refresh();
            });
            fields[i] = addDrawableChild(field);
        }
        int bottom = top + fixedHeight + previewHeight - 20;
        int button = (panelWidth - 12) / 3;
        addDrawableChild(ButtonWidget.builder(label("reset"), b -> preset(0))
                .dimensions(left,bottom,button,20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.gui.cancel"), b -> close())
                .dimensions(left+button+6,bottom,button,20).build());
        done = addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.gui.done"), b -> save())
                .dimensions(left+2*button+12,bottom,panelWidth-2*button-12,20).build());
        refresh();
    }

    private void preset(int index) {
        for (int i=0; i<fields.length; i++) {
            draft[i] = DescentConfig.rgbHex(FlightPalette.preset(index,i));
            fields[i].setText(draft[i]);
        }
        refresh();
    }

    private void refresh() {
        done.active = true;
        for (int i=0; i<fields.length; i++) {
            String value = draft[i];
            valid[i] = HEX.matcher(value).matches();
            done.active &= valid[i];
            fields[i].setEditableColor(valid[i] ? INK : ERROR);
            if (valid[i]) colors[i] = Integer.parseInt(value, value.length()-6, value.length(), 16);
        }
        activePreset = -1;
        if (!done.active) return;
        for (int i=0; i<presets.length; i++) {
            boolean matches = true;
            for (int k=0; k<colors.length; k++) matches &= colors[k] == FlightPalette.preset(i,k);
            if (matches) { activePreset = i; break; }
        }
    }

    private void save() {
        if (!done.active) return;
        DescentConfig.hudPrimary = colors[0];
        DescentConfig.hudSecondary = colors[1];
        DescentConfig.hudText = colors[2];
        DescentConfig.hudAlert = colors[3];
        DescentConfig.save();
        close();
    }

    @Override public void close() { client.setScreen(parent); }

    @Override public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx,mouseX,mouseY,delta);
        ctx.drawCenteredTextWithShadow(textRenderer,title,width/2,top,INK);
        preview(ctx);
        for (int i=0; i<presets.length; i++) {
            var b = presets[i];
            int x = b.getX(), y = b.getY();
            if (i == activePreset) ctx.drawBorder(x-1,y-1,b.getWidth()+2,b.getHeight()+2,INK);
            for (int j=0; j<colors.length; j++) {
                int start = x + 3 + j*(b.getWidth()-6)/4;
                int end = x + 3 + (j+1)*(b.getWidth()-6)/4;
                ctx.fill(start,y+15,end,y+17,0xff000000 | FlightPalette.preset(i,j));
            }
        }
        for (int i=0; i<fields.length; i++) {
            var field = fields[i];
            int x = field.getX()-23, y = field.getY();
            ctx.drawTextWithShadow(textRenderer,label(CHANNELS[i]),x,y-11,valid[i] ? INK : ERROR);
            ctx.fill(x,y,x+18,y+18,0xff000000 | colors[i]);
            ctx.drawBorder(x,y,18,18,valid[i] ? MUTED : ERROR);
        }
        ctx.drawCenteredTextWithShadow(textRenderer,label(done.active ? "hint" : "invalid"),
                width/2,done.getY()-14,done.active ? MUTED : ERROR);
    }

    private void preview(DrawContext ctx) {
        int y = top+14, centre = width/2, mid = y+previewHeight/2;
        int main = 0xff000000 | colors[0], accent = 0xff000000 | colors[1];
        ctx.fill(left,y,left+panelWidth,y+previewHeight,0xff071019);
        ctx.drawBorder(left,y,panelWidth,previewHeight,0xff344859);
        int span = (panelWidth-118)/2;
        meter(ctx,left+10,mid,span,main,"energy",8);
        meter(ctx,left+panelWidth-10-span,mid,span,accent,"shield",6);
        int cy = mid-5;
        for (int sign=-1; sign<=1; sign+=2) {
            int wing = centre + sign*11;
            ctx.fill(wing-4,cy,wing+5,cy+1,main);
            ctx.fill(wing,cy-3,wing+1,cy+4,main);
            ctx.fill(centre-3,cy+sign*6,centre+4,cy+sign*6+1,accent);
        }
        ctx.fill(centre-1,cy-1,centre+2,cy+2,0xff000000 | colors[2]);
        ctx.drawCenteredTextWithShadow(textRenderer,label("warning"),centre,mid+6,0xff000000 | colors[3]);
    }

    private void meter(DrawContext ctx, int x, int mid, int span, int color, String name, int filled) {
        int text = 0xff000000 | colors[2];
        ctx.drawTextWithShadow(textRenderer,label(name),x,mid-10,text);
        String value = Integer.toString(filled*10);
        ctx.drawTextWithShadow(textRenderer,value,x+span-textRenderer.getWidth(value),mid-10,text);
        for (int i=0; i<10; i++)
            ctx.fill(x+i*span/10,mid+3,x+(i+1)*span/10-1,mid+10,i<filled ? color : 0xff243342);
    }
}
