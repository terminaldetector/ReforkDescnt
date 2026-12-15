package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.render.DroneLoadoutPreview;
import com.terminaldetector.drmd.client.render.SolPilotRenderer;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.inventory.DroneSlot;
import com.terminaldetector.drmd.inventory.FlightCargo;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.text.Text;

/** Socket positions are defined once by DroneSlot, relative to the vanilla menu. */
public final class DroneInventoryPanel {
    private static final Text[] LABELS = {Text.translatable("container.drmd.drone_inventory.primary"),
            Text.translatable("container.drmd.drone_inventory.secondary"), Text.translatable("container.drmd.drone_inventory.auxiliary"),
            Text.translatable("container.drmd.drone_inventory.reserve"), Text.translatable("container.drmd.drone_inventory.engine")};
    private static final Text SOL_RIGHT = Text.translatable("container.drmd.drone_inventory.sol_right");
    public static final int WIDTH=316;
    private static final int ACTIVE=1,AUTO_LIGHT=2,GUIDING=4,HOLDING=8,DEFENSE=16,OBJECTIVE=32,CACHE=64;
    private static final String[] ACTIONS={"summon","light","exit","hold","follow","dismiss","torch","flare","objective","cache"};
    private static final int[] DISPLAY_ORDER={0,2,4,3,7,6,1,5,8,9};
    private final CommandButton[] commands=new CommandButton[ACTIONS.length];
    private final CargoTab[] cargo=new CargoTab[2];
    private int lastCargoTick=Integer.MIN_VALUE, cargoTier;
    private final MinecraftClient client=MinecraftClient.getInstance();
    private final PlayerScreenHandler handler;
    private final TextRenderer textRenderer;
    private final int first;
    private DroneLoadoutPreview preview;
    private int previewBank,x,y,displayedFlags=-1;
    private boolean solPreview,freePreview,visible,expedition;
    private Text status,defense;

    public DroneInventoryPanel(PlayerScreenHandler handler,TextRenderer font){
        this.handler=handler;
        textRenderer=font;
        first=DroneSlot.first(handler);
        for(int id:DISPLAY_ORDER)commands[id]=new CommandButton(0,0,63,id>=8?14:17,id);
        cargo[0]=new CargoTab(1,"I","II");
        cargo[1]=new CargoTab(2,"II","III");
    }
    public ButtonWidget[] buttons(){
        ButtonWidget[] buttons=new ButtonWidget[commands.length+cargo.length];
        System.arraycopy(commands,0,buttons,0,commands.length);
        System.arraycopy(cargo,0,buttons,commands.length,cargo.length);
        return buttons;
    }
    public boolean contains(double mx,double my){
        // The empty strip between cargo tabs must not count as an outside click with a held stack.
        if(cargo[0].visible && mx>=x && mx<x+176 && my>=y+166 && my<y+192)return true;
        return visible && mx>=x+178 && mx<x+WIDTH && my>=y-26 && my<y+192;
    }

    public void layout(int x,int y,boolean show){
        this.x=x;this.y=y;
        visible=show && first>=0;
        var player=client.player;
        boolean showCargo=show && player!=null && !player.isSpectator() && player.currentScreenHandler==handler;
        if(showCargo && lastCargoTick!=player.age){
            cargoTier=FlightCargo.tier(player);
            lastCargoTick=player.age;
        }
        for(var tab:cargo)tab.layout(showCargo);
        boolean inside=visible && player!=null && client.world!=null &&
                SubspaceSync.inside(client.world.getRegistryKey().getValue(),
                        player.getX(),player.getY(),player.getZ());
        if(inside!=expedition){expedition=inside;displayedFlags=-1;}
        for(int i=0;i<DISPLAY_ORDER.length;i++){
            var button=commands[DISPLAY_ORDER[i]];
            if(DISPLAY_ORDER[i]>=8){
                button.visible=visible&&expedition;
                button.setPosition(x+183+(DISPLAY_ORDER[i]-8)*65,y+68);
                continue;
            }
            button.visible=visible;
            button.setPosition(x+183+(i%2)*65,y+94+(i/2)*19);
        }
        if(!visible)return;
        int flags=((DroneSlot)handler.getSlot(first)).supporterFlags();
        if(flags!=displayedFlags){
            displayedFlags=flags;
            status=label(mode());
            defense=label(set(flags,DEFENSE)?"equipped":"unarmed");
            for(int id:DISPLAY_ORDER){
                var button=commands[id];
                String key=id==0&&set(flags,ACTIVE)?"recall":id==1&&set(flags,AUTO_LIGHT)?"light_off":id==2&&expedition?"gate":ACTIONS[id];
                button.setMessage(label(id==8?"objective.short":key));
                button.setTooltip(Tooltip.of(label(key+".hint")));
                button.marked=set(flags,ACTIVE)&&switch(id){
                    case 1->set(flags,AUTO_LIGHT);
                    case 2->set(flags,GUIDING)&&!set(flags,OBJECTIVE|CACHE);
                    case 8->set(flags,OBJECTIVE);
                    case 9->set(flags,CACHE);
                    case 3->set(flags,HOLDING);
                    case 4->!set(flags,HOLDING|GUIDING);
                    default->false;
                };
            }
        }
        var chart=inside?SubspaceSync.chart(client.world.getRegistryKey().getValue(),
                player.getX(),player.getY(),player.getZ()):null;
        for(int id:DISPLAY_ORDER){
            boolean available=switch(id){
                case 0->true;
                case 2->expedition||set(flags,ACTIVE);
                case 8->expedition;
                case 9->chart!=null&&chart.cache()!=null;
                default->set(flags,ACTIVE);
            };
            commands[id].active=available&&handler.getCursorStack().isEmpty();
        }
    }

    private void command(int id){
        if(visible && client.player!=null && client.player.currentScreenHandler==handler && handler.getCursorStack().isEmpty())
            ClientPlayNetworking.send(new ModNetworking.ActionPayload("guide"+id));
    }
    private static Text label(String name){return Text.translatable("container.drmd.supporter."+name);}
    private static boolean set(int flags,int mask){return (flags&mask)!=0;}
    private String mode(){
        if(!set(displayedFlags,ACTIVE))return "offline";
        if(set(displayedFlags,OBJECTIVE))return "route";
        if(set(displayedFlags,CACHE))return "route_cache";
        return set(displayedFlags,GUIDING)?"guiding":set(displayedFlags,HOLDING)?"holding":"following";
    }

    private void openCargo(int section){
        var player=client.player;
        if(player==null || player.isSpectator() || player.currentScreenHandler!=handler
                || handler!=player.playerScreenHandler || !handler.getCursorStack().isEmpty()
                || client.getNetworkHandler()==null || FlightCargo.tier(player)<=section)return;
        // Close container zero and the drone controls before the server can assign a new sync ID.
        // Do not install a client-only chest or send a second close after the open request.
        player.closeHandledScreen();
        ClientPlayNetworking.send(new ModNetworking.ActionPayload(section==1?"cargo_1":"cargo_2"));
    }

    private final class CargoTab extends ButtonWidget {
        private final int section;
        private final String number,required;
        private int lastTier=-1;
        CargoTab(int section,String number,String required){
            super(0,0,87,20,Text.empty(),button->DroneInventoryPanel.this.openCargo(section),DEFAULT_NARRATION_SUPPLIER);
            this.section=section;
            this.number=number;
            this.required=required;
        }
        void layout(boolean show){
            visible=show;
            boolean unlocked=cargoTier>section;
            active=show && unlocked && handler.getCursorStack().isEmpty();
            if(!show)return;
            setPosition(DroneInventoryPanel.this.x+(section-1)*89,DroneInventoryPanel.this.y+169);
            if(lastTier==cargoTier)return;
            lastTier=cargoTier;
            setMessage(unlocked?Text.translatable("drmd.cargo.open",number)
                    :Text.translatable("drmd.cargo.locked",required));
            setTooltip(Tooltip.of(unlocked?Text.translatable("drmd.cargo.open.hint",number)
                    :Text.translatable("drmd.cargo.locked.hint",number,required)));
        }
        @Override protected void renderWidget(DrawContext context,int mouseX,int mouseY,float delta){
            int left=getX(),top=getY(),right=left+getWidth(),bottom=top+getHeight();
            boolean hot=active && isSelected();
            int accent=active?0xff63d8dc:0xff80929c;
            context.fill(left,top,right,bottom,hot?accent:0xff385664);
            context.fill(left+1,top+1,right-1,bottom-1,hot?0xff2e4956:0xff101d26);
            context.fill(left,top,left+2,bottom,accent);
            fitted(context,getMessage(),left+getWidth()/2,top+6,getWidth()-8,active?0xe0ffff:0xa5becb);
        }
    }

    private final class CommandButton extends ButtonWidget {
        private boolean marked;
        private final int action;
        CommandButton(int left,int top,int width,int height,int id){
            super(left,top,width,height,label(ACTIONS[id]),button->DroneInventoryPanel.this.command(id),DEFAULT_NARRATION_SUPPLIER);
            action=id;
        }
        @Override protected void renderWidget(DrawContext context,int mouseX,int mouseY,float delta){
            int left=getX(),top=getY(),right=left+getWidth(),bottom=top+getHeight();
            boolean hot=active&&isSelected();
            int accent=action==5?0xffed997e:action==6||action==1||action==7?0xffefc56f:0xff63d8dc;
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


    public void draw(DrawContext ctx,int mx,int my){
        if(!visible)return;
        boolean sol=client.player!=null && client.player.getVehicle() instanceof PyroShipEntity ship && ship.isSolGlider();
        boolean free=SolPilotRenderer.freeHull(client.player);
        if(preview==null||solPreview!=sol||freePreview!=free){
            solPreview=sol;
            freePreview=free;
            preview=sol||free?new DroneLoadoutPreview(handler,sol):new DroneLoadoutPreview();
        }
        int left=x+178, mid=left+69;
        ctx.fill(left,y-26,x+WIDTH,y+192,0xff18252e);
        ctx.fill(left,y-26,x+WIDTH,y-24,0xff63d8dc);
        ctx.fill(left+5,y-9,x+WIDTH-5,y+34,0xff0d1721);
        for(int i=0;i<DroneSlot.COUNT;i++){
            var s=handler.getSlot(first+i);
            if(Math.abs(mx-x-s.x-8)<12 && my>=y+35 && my<y+65)previewBank=i;
        }
        fitted(ctx,Text.translatable("container.drmd.drone_inventory"),mid,y-20,128,0xe0edf4);
        preview.draw(ctx,handler.getSlot(first+previewBank).getStack(),previewBank,left+5,y-9,128,43);
        for(int i=0;i<DroneSlot.COUNT;i++){
            var s=handler.getSlot(first+i);
            int sx=x+s.x,sy=y+s.y;
            ctx.fill(sx-1,sy-1,sx+17,sy+17,i==previewBank?0xff63d8dc:0xff80929c);
            ctx.fill(sx,sy,sx+16,sy+16,0xff26353d);
            fitted(ctx,bankLabel(i),sx+8,y+36,24,i==previewBank?0xe0ffff:0xa5d8db);
        }
        ctx.fill(left+5,y+68,x+WIDTH-5,y+69,0xff385664);
        if(!expedition)fitted(ctx,Text.translatable("entity.drmd.supporter"),mid,y+72,128,0xe0edf4);
        fitted(ctx,status,mid,y+83,128,set(displayedFlags,ACTIVE)?0x72e7cf:0xa5becb);
        ctx.fill(left+5,y+172,x+WIDTH-5,y+187,0xff0d1721);
        fitted(ctx,defense,mid,y+176,124,set(displayedFlags,DEFENSE)?0x72e7cf:0xa5becb);
    }

    public void hint(DrawContext ctx,int mx,int my){
        if(!visible || mx<x+178 || !contains(mx,my)||!handler.getCursorStack().isEmpty())return;
        if(my>=y+172 && my<y+187)ctx.drawTooltip(textRenderer,label("defense.hint"),mx,my);
        for(int i=0;i<DroneSlot.COUNT;i++){
            var slot=handler.getSlot(first+i);
            if(!slot.hasStack() && Math.abs(mx-x-slot.x-8)<10 && my>=y+36 && my<y+64)
                ctx.drawTooltip(textRenderer,socketHint(i),mx,y+80);
        }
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
