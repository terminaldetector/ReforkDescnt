package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.render.DroneLoadoutPreview;
import com.terminaldetector.drmd.inventory.DroneInventoryHandler;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.tooltip.HoveredTooltipPositioner;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;

public final class DroneInventoryScreen extends HandledScreen<DroneInventoryHandler> {
    private static final Text[] LABELS = {Text.translatable("container.drmd.drone_inventory.primary"),
            Text.translatable("container.drmd.drone_inventory.secondary"), Text.translatable("container.drmd.drone_inventory.auxiliary"),
            Text.translatable("container.drmd.drone_inventory.reserve"), Text.translatable("container.drmd.drone_inventory.engine")};
    private static final Text SOL_RIGHT = Text.translatable("container.drmd.drone_inventory.sol_right");
    private static final int PANEL_WIDTH=308, ACTIVE=1, AUTO_LIGHT=2, GUIDING=4, HOLDING=8, DEFENSE=16;
    private static final String[] ACTIONS={"summon","light","exit","hold","follow","dismiss","torch"};
    private static final int[] DISPLAY_ORDER={0,4,3,2,1,6,5};
    private final CommandButton[] commands=new CommandButton[ACTIONS.length];
    private boolean compact, showCommands;
    private int displayedFlags=-1;
    private static final Text SUPPORTER=Text.translatable("entity.drmd.supporter");
    private Text status,lightStatus,defenseStatus;
    private DroneLoadoutPreview preview;
    private int previewBank;
    private boolean solPreview;

    public DroneInventoryScreen(DroneInventoryHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        backgroundWidth = 176; backgroundHeight = 212; playerInventoryTitleY = 114;
    }

    @Override protected void init() {
        // The entire side panel fits the vanilla minimum 320 × 240 scaled GUI. In
        // smaller windows the commands share the preview area, never a slot.
        compact=width<PANEL_WIDTH;
        backgroundWidth=compact?176:PANEL_WIDTH;
        super.init();
        preview=null;
        if(compact){
            addDrawableChild(ButtonWidget.builder(label(showCommands?"preview":"tab"),button->{
                showCommands=!showCommands;
                button.setMessage(label(showCommands?"preview":"tab"));
                refreshCommands();
            }).dimensions(x+116,y+2,56,14).build());
        }
        for(int i=0;i<DISPLAY_ORDER.length;i++){
            int id=DISPLAY_ORDER[i];
            int left=compact?x+5+84*(i%2):x+186;
            int top=compact?y+19+15*(i/2):y+38+i*19;
            commands[id]=addDrawableChild(new CommandButton(left,top,compact?82:116,compact?14:17,id));
        }
        refreshCommands();
    }

    private static Text label(String name){return Text.translatable("container.drmd.supporter."+name);}
    private static boolean set(int flags,int mask){return (flags&mask)!=0;}
    private String mode(){
        if(!set(displayedFlags,ACTIVE))return "offline";
        return set(displayedFlags,GUIDING)?"guiding":set(displayedFlags,HOLDING)?"holding":"following";
    }

    private void refreshCommands(){
        displayedFlags=handler.supporterFlags();
        status=label(mode());
        lightStatus=label(set(displayedFlags,AUTO_LIGHT)?"auto_on":"auto_off");
        defenseStatus=label(set(displayedFlags,DEFENSE)?"equipped":"unarmed");
        boolean active=set(displayedFlags,ACTIVE);
        for(int id=0;id<commands.length;id++){
            var button=commands[id];
            button.visible=!compact||showCommands;
            button.active=button.visible&&(active||id==0);
            String key=id==0&&active?"recall":id==1&&set(displayedFlags,AUTO_LIGHT)?"light_off":ACTIONS[id];
            button.setMessage(label(key));
            button.setTooltip(Tooltip.of(label(key+".hint")));
            button.marked=active&&switch(id){
                case 1->set(displayedFlags,AUTO_LIGHT);
                case 2->set(displayedFlags,GUIDING);
                case 3->set(displayedFlags,HOLDING);
                case 4->!set(displayedFlags,HOLDING|GUIDING);
                default->false;
            };
        }
    }

    private void command(int id){
        if(client!=null&&client.interactionManager!=null&&client.player!=null&&client.player.currentScreenHandler==handler)
            client.interactionManager.clickButton(handler.syncId,id);
    }

    private final class CommandButton extends ButtonWidget {
        private boolean marked;
        private final int action;
        CommandButton(int left,int top,int width,int height,int id){
            super(left,top,width,height,label(ACTIONS[id]),button->DroneInventoryScreen.this.command(id),DEFAULT_NARRATION_SUPPLIER);
            action=id;
        }
        @Override protected void renderWidget(DrawContext context,int mouseX,int mouseY,float delta){
            int left=getX(),top=getY(),right=left+getWidth(),bottom=top+getHeight();
            boolean hot=active&&isSelected();
            int accent=action==5?0xffed997e:action==6||action==1?0xffefc56f:0xff63d8dc;
            context.fill(left,top,right,bottom,hot?accent:marked?0xff32727b:0xff2b414c);
            context.fill(left+1,top+1,right-1,bottom-1,hot?0xff2e4956:marked?0xff1a3842:0xff101d26);
            context.fill(left,top,left+2,bottom,active&&(marked||hot||action==0)?accent:0xff385664);
            fitted(context,getMessage(),left+getWidth()/2,top+(getHeight()-8)/2,getWidth()-8,
                    !active?0x80969e:marked?accent:0xe0edf4);
        }
    }

    private void fitted(DrawContext context,Text text,int cx,int top,int width,int color){
        float scale=Math.min(1f,(float)width/Math.max(1,textRenderer.getWidth(text)));
        var pose=context.getMatrices();
        pose.push();
        pose.translate(cx,top,0);
        pose.scale(scale,scale,1);
        context.drawCenteredTextWithShadow(textRenderer,text,0,0,color);
        pose.pop();
    }

    private void drawSupporter(DrawContext context){
        if(compact){
            if(showCommands)fitted(context,status,x+130,y+67,80,0xa5d8db);
            return;
        }
        int left=x+180;
        context.fill(left,y,left+128,y+212,0xee18252e);
        context.fill(left,y,left+128,y+2,0xff63d8dc);
        context.fill(left+6,y+19,left+122,y+34,0xff0d1721);
        fitted(context,SUPPORTER,left+64,y+7,116,0xe0edf4);
        fitted(context,status,left+64,y+22,110,set(displayedFlags,ACTIVE)?0x72e7cf:0xa5becb);
        context.fill(left+6,y+174,left+122,y+206,0xff0d1721);
        boolean light=set(displayedFlags,AUTO_LIGHT),defense=set(displayedFlags,DEFENSE);
        fitted(context,lightStatus,left+64,y+178,110,light?0xefc56f:0xa5becb);
        fitted(context,defenseStatus,left+64,y+193,110,defense?0x72e7cf:0xa5becb);
    }

    @Override protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        boolean mountedSol = client != null && client.player != null && client.player.getVehicle() instanceof PyroShipEntity ship && ship.isSolGlider();
        if (preview == null || mountedSol != solPreview) {
            solPreview = mountedSol;
            preview = mountedSol ? new DroneLoadoutPreview(handler) : new DroneLoadoutPreview();
        }
        for (int i = 0; i < 5; i++) {
            var slot = handler.getSlot(i);
            int slotX = x + slot.x;
            int slotY = y + slot.y;
            if (mouseX >= slotX - 2 && mouseX < slotX + 18 && mouseY >= slotY - 12 && mouseY < slotY + 18)
                previewBank = i;
        }
        context.fill(x, y, x + 176, y + 212, 0xee18252e);
        context.fill(x + 4, y + 18, x + 172, y + 79, 0xff0d1721);
        drawSupporter(context);
        if (!compact || !showCommands) {
            preview.draw(context, handler.getSlot(previewBank).getStack(), previewBank, x + 4, y + 29, 168, 49);
            context.drawText(textRenderer, Text.translatable("container.drmd.drone_inventory.preview", bankLabel(previewBank)), x + 8, y + 20, 0xa5d8db, false);
        }
        for (int row = 0; row < 4; row++) for (int col = 0; col < 9; col++) {
            int slotX = x + 8 + col * 18, slotY = y + (row == 3 ? 184 : 126 + row * 18);
            context.fill(slotX - 1, slotY - 1, slotX + 17, slotY + 17, 0xff647987);
            context.fill(slotX, slotY, slotX + 16, slotY + 16, 0xff101c25);
        }
        for (int i = 0; i < 5; i++) {
            int slotX = x + handler.getSlot(i).x;
            context.fill(slotX - 1, y + 90, slotX + 17, y + 108, i == previewBank ? 0xff63d8dc : 0xff80929c);
            context.fill(slotX, y + 91, slotX + 16, y + 107, 0xff26353d);
            Text label = bankLabel(i);
            float scale = Math.min(1.0f, 30.0f / Math.max(1, textRenderer.getWidth(label)));
            var matrices = context.getMatrices();
            matrices.push();
            matrices.translate(slotX + 8, y + 80, 0);
            matrices.scale(scale, scale, 1.0f);
            context.drawCenteredTextWithShadow(textRenderer, label, 0, 0, i == previewBank ? 0xe0ffff : 0xa5d8db);
            matrices.pop();
        }
    }

    @Override protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        if(compact)fitted(context,title,59,6,108,0xe0edf4);
        else context.drawText(textRenderer, title, 8, 6, 0xe0edf4, false);
        context.drawText(textRenderer, playerInventoryTitle, 8, 114, 0xa5becb, false);
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        if(displayedFlags!=handler.supporterFlags())refreshCommands();
        super.render(context, mouseX, mouseY, delta);
        if (compact && showCommands && isPointWithinBounds(89,64,82,14,mouseX,mouseY)) {
            context.drawTooltip(textRenderer,java.util.List.of(status,lightStatus,defenseStatus),mouseX,mouseY);
            return;
        }
        if (!compact && isPointWithinBounds(186,174,116,32,mouseX,mouseY)) {
            var hint=label(mouseY<y+190?"light.hint":"defense.hint");
            context.drawTooltip(textRenderer,textRenderer.wrapLines(hint,Math.min(width-32,180)),HoveredTooltipPositioner.INSTANCE,mouseX,mouseY);
            return;
        }
        for (int bank = 0; bank < LABELS.length; bank++) {
            var slot = handler.getSlot(bank);
            if (!isPointWithinBounds(slot.x, slot.y, 16, 16, mouseX, mouseY)) continue;
            // Vanilla puts its tooltip just above this anchor. Keep that background above
            // the equipment captions even when the pointer is centered over a socket.
            int tooltipY = Math.min(mouseY, y + 79);
            if (slot.hasStack()) drawMouseoverTooltip(context, mouseX, tooltipY);
            else context.drawTooltip(textRenderer, socketHint(bank), mouseX, tooltipY);
            return;
        }
        drawMouseoverTooltip(context, mouseX, mouseY);
    }

    private Text bankLabel(int bank) {
        return bank == 3 && solPreview ? SOL_RIGHT : LABELS[bank];
    }

    private Text socketHint(int bank) {
        return switch (bank) {
            case 0 -> Text.translatable("container.drmd.drone_inventory.primary.hint", client.options.attackKey.getBoundKeyLocalizedText());
            case 1 -> Text.translatable("container.drmd.drone_inventory.secondary.hint", client.options.useKey.getBoundKeyLocalizedText());
            case 2 -> Text.translatable("container.drmd.drone_inventory.auxiliary.hint", DescentKeybinds.auxiliary.getBoundKeyLocalizedText());
            case 3 -> solPreview ? Text.translatable("container.drmd.drone_inventory.sol_right.hint", DescentKeybinds.solRightWeapon.getBoundKeyLocalizedText())
                    : Text.translatable("container.drmd.drone_inventory.reserve.hint");
            default -> Text.translatable("container.drmd.drone_inventory.engine.hint", DescentKeybinds.alwaysRun.getBoundKeyLocalizedText());
        };
    }
}
