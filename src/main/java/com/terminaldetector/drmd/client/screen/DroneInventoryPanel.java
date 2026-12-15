package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.render.DroneLoadoutPreview;
import com.terminaldetector.drmd.client.hud.FlightPalette;
import com.terminaldetector.drmd.energy.ModuleEnergy;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.inventory.DroneSlot;
import com.terminaldetector.drmd.inventory.FlightRack;
import com.terminaldetector.drmd.inventory.FlightCargo;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Locale;

/** Socket positions are defined once by DroneSlot, relative to the vanilla menu. */
public final class DroneInventoryPanel {
    private static final String EQUIPMENT = "container.drmd.drone_inventory";
    private static final int LEFT=178, TOP=-34, BOTTOM=198;
    // This rectangle is disjoint from every 18x18 vanilla slot hitbox, including its gutters.
    private static final int VIEW_X=207, VIEW_Y=6, VIEW_WIDTH=80, VIEW_HEIGHT=48;
    private static final int[] MODULES={0,5,1,6,2,3};
    private static final String[] CODES={"1L","2L","3","4","","1R","2R"};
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
    private boolean solPreview,visible,expedition;
    private int inspectionButton=-1;
    private Text status,defense;
    private final ItemStack[] equipment=new ItemStack[DroneSlot.COUNT];
    private ModuleEnergy.Budget power;
    private float regen;
    private Text powerLabel;

    public DroneInventoryPanel(PlayerScreenHandler handler,TextRenderer font){
        this.handler=handler;
        textRenderer=font;
        first=DroneSlot.first(handler);
        for(int id:DISPLAY_ORDER)commands[id]=new CommandButton(0,0,63,id>=8?13:15,id);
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
        return visible && mx>=x+LEFT && mx<x+WIDTH && my>=y+TOP && my<y+BOTTOM;
    }

    private boolean overHull(double mx,double my){
        return visible && mx>=x+VIEW_X && mx<x+VIEW_X+VIEW_WIDTH && my>=y+VIEW_Y && my<y+VIEW_Y+VIEW_HEIGHT;
    }

    public boolean beginInspection(double mx,double my,int button){
        if(preview==null || button<0 || button>1 || !overHull(mx,my) || !handler.getCursorStack().isEmpty())return false;
        inspectionButton=button;
        if(button==1)preview.resetView();
        return true;
    }

    public boolean dragInspection(int button,double dx,double dy){
        if(inspectionButton!=button || !visible || preview==null)return false;
        if(button==0)preview.orbit(dx,dy);
        return true;
    }

    public boolean endInspection(int button){
        if(inspectionButton!=button)return false;
        inspectionButton=-1;
        return true;
    }

    public void layout(int x,int y,boolean show){
        this.x=x;this.y=y;
        visible=show && first>=0;
        if(!visible || !handler.getCursorStack().isEmpty())inspectionButton=-1;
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
                button.setPosition(x+183+(DISPLAY_ORDER[i]-8)*65,y+91);
                continue;
            }
            button.visible=visible;
            button.setPosition(x+183+(i%2)*65,y+116+(i/2)*17);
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
        if(!visible || client.player==null)return;
        // On foot these same slots configure the personal Sol for the next takeoff.
        boolean sol=!(client.player.getVehicle() instanceof PyroShipEntity ship) || ship.isSolGlider();
        if(preview==null || solPreview!=sol){
            solPreview=sol;
            preview=sol?new DroneLoadoutPreview(equipment):new DroneLoadoutPreview();
        }
        readEquipment();
        int left=x+LEFT, mid=x+(LEFT+WIDTH)/2;
        FlightPalette palette=FlightPalette.current();
        int hot=inspectionButton<0?socketAt(mx,my):-1;
        if(hot>=0)previewBank=hot;
        boolean inspect=inspectionButton>=0 || overHull(mx,my) && handler.getCursorStack().isEmpty();

        ctx.fill(left,y+TOP,x+WIDTH,y+BOTTOM,0xff14232d);
        ctx.fill(left,y+TOP,x+WIDTH,y+TOP+2,palette.secondary());
        ctx.fill(left+4,y+TOP+5,left+6,y+TOP+13,palette.primary());
        Text title=hot>=0?socketHint(hot):Text.translatable(inspect?EQUIPMENT+".orbit":sol?EQUIPMENT+".customization":EQUIPMENT);
        fitted(ctx,title,mid,y-29,118,inspect?palette.secondary():palette.text());

        int vx=x+VIEW_X,vy=y+VIEW_Y;
        ctx.fill(vx-1,vy-1,vx+VIEW_WIDTH+1,vy+VIEW_HEIGHT+1,inspect?palette.secondary():0xff35525e);
        ctx.fill(vx,vy,vx+VIEW_WIDTH,vy+VIEW_HEIGHT,0xff08121c);
        for(int i=8;i<VIEW_WIDTH;i+=8)ctx.fill(vx+i,vy,vx+i+1,vy+VIEW_HEIGHT,0xff112534);
        for(int i=8;i<VIEW_HEIGHT;i+=8)ctx.fill(vx,vy+i,vx+VIEW_WIDTH,vy+i+1,0xff112534);
        preview.draw(ctx,handler.getSlot(first+previewBank).getStack(),previewBank,vx,vy,VIEW_WIDTH,VIEW_HEIGHT);
        for(int i=0;i<DroneSlot.COUNT;i++)drawSocket(ctx,i,hot==i,palette);

        ctx.fill(left+5,y+76,x+WIDTH-5,y+89,0xff091722);
        fitted(ctx,powerLabel,mid,y+78,122,power.perSecond()>regen?palette.primary():palette.secondary());
        if(!expedition)fitted(ctx,Text.translatable("entity.drmd.supporter"),mid,y+93,128,0xe0edf4);
        fitted(ctx,status,mid,y+106,128,set(displayedFlags,ACTIVE)?0x72e7cf:0xa5becb);
        ctx.fill(left+5,y+184,x+WIDTH-5,y+196,0xff0d1721);
        fitted(ctx,defense,mid,y+186,124,set(displayedFlags,DEFENSE)?0x72e7cf:0xa5becb);
    }

    private void readEquipment(){
        for(int i=0;i<equipment.length;i++)equipment[i]=handler.getSlot(first+i).getStack();
        // Automatic feeds are drawn only on the model. Their stacks must stay in the
        // vanilla inventory and the empty socket must still accept a manual override.
        if(solPreview){
            var hand=client.player.getMainHandStack();
            if(equipment[2].isEmpty() && FlightRack.sector(hand)==FlightRack.LOWER)equipment[2]=hand;
            if(equipment[3].isEmpty())equipment[3]=FlightRack.sector(hand)==FlightRack.UPPER?
                    hand:FlightRack.first(client.player,FlightRack.UPPER);
        }
        var current=ModuleEnergy.loadout(equipment[0],equipment[1],equipment[2],equipment[3],equipment[5],equipment[6]);
        if(power==null || power.perSecond()!=current.perSecond())
            powerLabel=Text.translatable(EQUIPMENT+".power",decimal(current.perSecond()));
        power=current;
        regen=ModuleEnergy.regen(DescentClientState.preset);
    }

    private static String decimal(float value){
        return String.format(Locale.ROOT,"%.1f",value);
    }

    private void powerHint(DrawContext ctx,int mx,int my){
        var lines=new ArrayList<Text>();
        lines.add(powerLabel);
        float ungrouped=0;
        for(int i:MODULES){
            var stack=equipment[i];
            if(stack.isEmpty())continue;
            Text module=Text.literal(CODES[i]+" ").append(stack.getName());
            float rate=ModuleEnergy.module(stack).perSecond();
            lines.add(Text.translatable(EQUIPMENT+".rate",module,decimal(rate)));
            ungrouped+=rate;
        }
        if(ungrouped-power.perSecond()>.01f)lines.add(Text.translatable(EQUIPMENT+".shared"));
        lines.add(Text.translatable(EQUIPMENT+".burst",decimal(power.burst())));
        lines.add(Text.translatable(EQUIPMENT+".regen",decimal(regen)));
        float net=regen-power.perSecond();
        lines.add(Text.translatable(EQUIPMENT+".balance",(net>0?"+":"")+decimal(net)));
        ctx.drawTooltip(textRenderer,lines,mx,my);
    }

    private int socketAt(double mx,double my){
        for(int i=0;i<DroneSlot.COUNT;i++){
            var slot=handler.getSlot(first+i);
            if(!solPreview && i>=5 && !slot.hasStack())continue;
            double dx=mx-x-slot.x,dy=my-y-slot.y;
            if(dx>=-1 && dy>=-1 && dx<17 && dy<17)return i;
        }
        return -1;
    }

    private void drawSocket(DrawContext ctx,int bank,boolean hot,FlightPalette palette){
        var slot=handler.getSlot(first+bank);
        int sx=x+slot.x,sy=y+slot.y;
        if(!solPreview && bank>=5 && !slot.hasStack())return;
        var held=handler.getCursorStack();
        boolean accepts=!held.isEmpty() && slot.canInsert(held);
        boolean locked=blockedByPeer(bank);
        int accent=(bank==0 || bank==5 || bank==2)?palette.primary():palette.secondary();
        int edge=hot && !held.isEmpty() && !accepts?palette.alert()
                :hot?palette.highlight():accepts || slot.hasStack()?accent:locked?0xff394a54:0xff547481;
        ctx.fill(sx-1,sy-1,sx+17,sy+17,edge);
        ctx.fill(sx,sy,sx+16,sy+16,hot?0xff2e4956:0xff08141e);
        if(!slot.hasStack()){
            ctx.fill(sx+5,sy+8,sx+12,sy+9,edge);
            if(!locked)ctx.fill(sx+8,sy+5,sx+9,sy+12,edge);
        }
        if(bank==4){
            fitted(ctx,Text.translatable(EQUIPMENT+".engine"),sx+35,sy+4,29,palette.text());
        }else if(bank<2 || bank>=5){
            fitted(ctx,Text.literal(CODES[bank]).append(" ").append(binding(bank)),sx+8,
                    bank==0||bank==5?sy+19:sy-11,26,hot?palette.highlight():accent);
        }else if(bank==3 && !solPreview){
            fitted(ctx,Text.translatable(EQUIPMENT+".reserve"),sx+39,sy+4,37,palette.text());
        }else{
            fitted(ctx,Text.literal(CODES[bank]+" ").append(binding(bank)),sx+36,sy+4,32,hot?palette.highlight():accent);
            if(!slot.hasStack() && !equipment[bank].isEmpty())fitted(ctx,Text.literal("AUTO"),sx+63,sy+4,17,palette.text());
        }
    }

    private boolean blockedByPeer(int bank){
        int partner=FlightRack.partner(bank);
        if(partner<0)return false;
        var other=handler.getSlot(first+partner).getStack();
        if(other.isEmpty())return false;
        var cursor=handler.getCursorStack();
        return FlightRack.exclusive(other) || !cursor.isEmpty() && FlightRack.exclusive(cursor);
    }

    public void hint(DrawContext ctx,int mx,int my){
        if(!visible || inspectionButton>=0 || mx<x+LEFT || !contains(mx,my) || !handler.getCursorStack().isEmpty())return;
        if(my>=y+184 && my<y+196)ctx.drawTooltip(textRenderer,label("defense.hint"),mx,my);
        if(my>=y+76 && my<y+89 && power!=null)powerHint(ctx,mx,my);
        int bank=socketAt(mx,my);
        if(bank>=0 && !handler.getSlot(first+bank).hasStack())ctx.drawTooltip(textRenderer,socketHint(bank),mx,my);
    }

    private KeyBinding key(int bank){
        return switch(bank){
            case 0,5 -> client.options.attackKey;
            case 1,6 -> client.options.useKey;
            case 2 -> DescentKeybinds.auxiliary;
            case 3 -> DescentKeybinds.solRightWeapon;
            default -> DescentKeybinds.alwaysRun;
        };
    }

    private Text binding(int bank){
        var key=key(bank);
        return switch(key.getBoundKeyTranslationKey()){
            case "key.mouse.left" -> Text.translatable("hud.drmd.key_left");
            case "key.mouse.right" -> Text.translatable("hud.drmd.key_right");
            case "key.mouse.middle" -> Text.literal("MB3");
            case "key.mouse.4" -> Text.literal("MB4");
            default -> key.getBoundKeyLocalizedText();
        };
    }

    private Text socketHint(int bank){
        if(blockedByPeer(bank))return Text.translatable(EQUIPMENT+".exclusive");
        if(bank==3 && !solPreview)return Text.translatable(EQUIPMENT+".reserve.hint");
        String name=switch(bank){
            case 0,5 -> "primary";
            case 1,6 -> "secondary";
            case 2 -> "lower";
            case 3 -> "upper";
            default -> "engine";
        };
        var hint=Text.translatable(EQUIPMENT+"."+name+".hint",key(bank).getBoundKeyLocalizedText());
        return bank==4?hint:Text.literal(CODES[bank]+" · ").append(hint);
    }
}
