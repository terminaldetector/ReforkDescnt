package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.hud.WireMapRenderer;
import com.terminaldetector.drmd.client.hud.WireMapRenderer.Landmark;
import com.terminaldetector.drmd.client.hud.WireMapSurvey;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.network.BabelSync;
import com.terminaldetector.drmd.network.IntelSync;
import com.terminaldetector.drmd.network.SubspaceSync;
import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

/** Local, live inventory display. No minimap task survives leaving the screen. */
public final class WireMapScreen extends Screen {
    private static final int ALL=Integer.MAX_VALUE;
    private static final String[] MODES={"overview","section","contacts"};
    private final InventoryScreen parent;
    private final ClientWorld source;
    private final WireMapSurvey survey=new WireMapSurvey();
    private final WireMapRenderer renderer=new WireMapRenderer();
    private Tab mirrors;
    private final Tab[] tabs=new Tab[3];
    private float yaw=35,pitch=30,zoom=1;
    private int mode,slice=ALL;
    private boolean returning;

    public WireMapScreen(InventoryScreen parent,ClientWorld world){
        super(label("title"));
        this.parent=parent;
        source=world;
    }
    private static Text label(String key,Object... args){return Text.translatable("drmd.map."+key,args);}

    @Override protected void init(){
        int w=Math.min(100,(width-93)/3);
        for(int i=0;i<3;i++){
            int index=i;
            tabs[i]=addDrawableChild(new Tab(8+i*w,24,w-2,label(MODES[i]),b->select(index),i));
        }
        addDrawableChild(new Tab(width-78,24,70,label("back"),b->close(),-1));
        addDrawableChild(new Tab(8,height-26,60,label("reset"),b->{
            yaw=35;pitch=30;zoom=1;slice=mode==1?1:ALL;
        },-1));
        addDrawableChild(new Tab(71,height-26,60,label("top"),b->{yaw=0;pitch=90;},-1));
        addDrawableChild(new Tab(134,height-26,22,Text.literal("−"),b->scale(-1),-1));
        addDrawableChild(new Tab(159,height-26,22,Text.literal("+"),b->scale(1),-1));
        addDrawableChild(new Tab(width-58,height-26,23,Text.literal("Y−"),b->cut(-1),-2));
        addDrawableChild(new Tab(width-32,height-26,24,Text.literal("Y+"),b->cut(1),-2));
        mirrors=addDrawableChild(new Tab(184,height-26,Math.max(1,Math.min(82,width-245)),label("mirrors",0),b->{
            if(!mirrors.active || !mirrors.visible || client.world!=source || client.player==null
                    || client.player.currentScreenHandler!=parent.getScreenHandler()
                    || !parent.getScreenHandler().getCursorStack().isEmpty())return;
            com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking.send(
                    new com.terminaldetector.drmd.network.ModNetworking.ActionPayload("guide10"));
            close();
        },-1));
        mirrors.setTooltip(Tooltip.of(label("mirrors.hint")));
        refresh();
    }
    private void refresh(){
        var pilot=client.player;
        var chart=SubspaceSync.chart(source.getRegistryKey().getValue(),pilot.getX(),pilot.getY(),pilot.getZ());
        mirrors.visible=chart!=null && chart.alcove()!=null && mirrors.getWidth()>=48;
        mirrors.active=mirrors.visible && parent.getScreenHandler().getCursorStack().isEmpty();
        if(mirrors.visible)mirrors.setMessage(label("mirrors",Integer.bitCount(chart.scannedWalls())));
        var bag=client.player.getInventory();
        for(int i=1;i<3;i++){
            boolean available=bag.count(i==1?ModItems.SURVEY_MAP_MODULE:ModItems.TACTICAL_MAP_MODULE)>0;
            var tab=tabs[i];
            if(tab.active!=available || tab.getTooltip()==null){
                tab.active=available;
                tab.setTooltip(Tooltip.of(label(MODES[i]+(available?".hint":".need"))));
            }
        }
        if(!tabs[mode].active)select(0);
    }
    private void select(int id){
        if(!tabs[id].active)return;
        mode=id;
        slice=id==1?1:ALL;
    }
    private void cut(int step){if(mode==1)slice=MathHelper.clamp(slice+step,-12,12);}
    private void scale(double step){zoom=MathHelper.clamp((float)(zoom*Math.pow(1.16,step)),.35f,5f);}

    @Override public boolean shouldPause(){return false;}
    @Override public void tick(){
        if(client.player==null || client.world!=source || !client.player.isAlive()
                || client.player.currentScreenHandler!=parent.getScreenHandler()){
            client.setScreen(null);
            return;
        }
        refresh();
        survey.tick(client);
    }
    @Override public void close(){
        returning=client.player!=null && client.world==source && client.player.isAlive()
                && client.player.currentScreenHandler==parent.getScreenHandler();
        client.setScreen(returning?parent:null);
    }
    @Override public void removed(){
        // Only finish the original container if the map was interrupted (e.g. by another menu).
        if(!returning)parent.removed();
        super.removed();
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(client.options.inventoryKey.matchesKey(key,scan)||DescentKeybinds.customize.matchesKey(key,scan)){
            close();return true;
        }
        switch(key){
            case GLFW.GLFW_KEY_1,GLFW.GLFW_KEY_2,GLFW.GLFW_KEY_3 -> select(key-GLFW.GLFW_KEY_1);
            case GLFW.GLFW_KEY_PAGE_UP -> cut(1);
            case GLFW.GLFW_KEY_PAGE_DOWN -> cut(-1);
            case GLFW.GLFW_KEY_LEFT -> yaw-=5;
            case GLFW.GLFW_KEY_RIGHT -> yaw+=5;
            case GLFW.GLFW_KEY_UP -> pitch=Math.min(90,pitch+5);
            case GLFW.GLFW_KEY_DOWN -> pitch=Math.max(-89,pitch-5);
            default -> {return super.keyPressed(key,scan,modifiers);}
        }
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button!=0||y<46||y>height-46)return super.mouseDragged(x,y,button,dx,dy);
        yaw=MathHelper.wrapDegrees(yaw+(float)dx*.7f);
        pitch=MathHelper.clamp(pitch-(float)dy*.7f,-89f,90f);
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double amount){
        if(mode==1 && hasShiftDown())cut((int)Math.signum(amount));else scale(amount);
        return true;
    }

    @Override public void renderBackground(DrawContext ctx,int mouseX,int mouseY,float delta){}
    @Override public void render(DrawContext ctx,int mx,int my,float delta){
        if(client.player==null||client.world!=source)return;
        ctx.fill(0,0,width,height,0xff09151e);
        ctx.fill(8,46,width-8,height-46,0xff061019);
        ctx.fill(8,45,width-8,46,0xff387586);
        ctx.fill(8,height-46,width-8,height-45,0xff387586);
        ctx.drawText(textRenderer,title,9,9,0x9cf3ff,false);
        var p=client.player.getBlockPos();
        String coords="X "+p.getX()+"   Y "+p.getY()+"   Z "+p.getZ();
        right(ctx,coords,width-9,9,0xacccd2);
        var world=client.world.getRegistryKey().getValue();
        var story=BabelSync.current(world);
        var expedition=SubspaceSync.current(world);
        WireMapRenderer.Waypoint waypoint=null;
        int mapTop=46;
        if(SubspaceScreen.hasRoute(expedition)){
            waypoint=new WireMapRenderer.Waypoint(WireMapRenderer.destination(expedition.target()),expedition.objective(),true);
        }else if(story.available() && story.target()!=null && story.objective()>0){
            waypoint=new WireMapRenderer.Waypoint(WireMapRenderer.destination(story.target()),story.objective());
        }
        if(waypoint!=null)mapTop+=missionStrip(ctx,waypoint);
        var pilot=client.player;
        var chart=SubspaceSync.chart(world,pilot.getX(),pilot.getY(),pilot.getZ());
        if(chart!=null)mapTop+=chartLegend(ctx,chart,mapTop);
        var intel=IntelSync.pin(world);
        if(intel!=null)mapTop+=reportStrip(ctx,intel,mapTop);
        // Keep the legend outside the projection. A southbound destination
        // or a low contact should never be hidden beneath the module labels.
        int mapHeight=height-63-mapTop;
        int mapBottom=mapTop+mapHeight;
        ctx.fill(9,mapBottom,width-9,mapBottom+1,0xff264858);
        renderer.draw(ctx,client,survey,9,mapTop,width-18,mapHeight,yaw,pitch,zoom,slice,mode,
                waypoint,chart,intel==null?null:intel.pos(),delta);
        int progress=survey.progress();
        if(progress<100){
            ctx.fill(8,44,8+(width-16)*progress/100,46,0xff58e2ea);
            if(waypoint==null)ctx.drawTextWithShadow(textRenderer,label("scanning",progress),15,mapTop+7,0x8acee9);
        }
        if(mode==1 && survey.progress()>0){
            right(ctx,"Y "+(MathHelper.floor(survey.origin().y)+slice),width-15,mapTop+7,0xd4fbff);
        }
        String status=Math.round(zoom*100)+"%";
        right(ctx,status,width-14,height-60,0x8ac7da);
        legend(ctx,height-59);
        ctx.drawText(textRenderer,label(mode==1?"cut":"controls"),9,height-40,0xa7c9d6,false);
        super.render(ctx,mx,my,delta);
        if(mx<9 || mx>=width-9 || my<mapTop || my>=mapBottom)return;
        if(chart!=null || intel!=null){
            var mark=renderer.hovered(mx,my);
            if(mark!=null){
                var pos=mark==Landmark.INTEL && intel!=null?intel.pos():chart==null?null:mark.at(chart);
                if(mark==Landmark.MIRRORS && chart!=null){
                    ctx.drawTooltip(textRenderer,label("mirrors.hint"),mx,my);
                    return;
                }
                if(pos!=null)ctx.drawTooltip(textRenderer,label("chart.position",mark.code,pos.getX(),pos.getY(),pos.getZ(),
                        Math.round(pilot.getPos().distanceTo(mark==Landmark.INTEL?WireMapRenderer.destination(pos):Vec3d.ofCenter(pos)))),mx,my);
                return;
            }
        }
        if(mode==2){
            var actor=renderer.hoveredContact(mx,my);
            if(actor!=null){
                var offset=actor.getLerpedPos(delta).subtract(pilot.getLerpedPos(delta));
                long dy=Math.round(offset.y);
                var range=label("report.range",Math.round(offset.length()),dy>0?"+"+dy:Long.toString(dy));
                ctx.drawTooltip(textRenderer,Text.empty().append(actor.getDisplayName()).append("  ").append(range),mx,my);
            }
        }
    }
    /** Exact 3D range and independently useful horizontal / signed vertical distances.
     * Reserve this strip outside the projection so even a due-north marker stays visible. */
    private int missionStrip(DrawContext ctx,WireMapRenderer.Waypoint waypoint){
        Vec3d delta=waypoint.target().subtract(client.player.getPos());
        long altitude=Math.round(delta.y);
        var name=waypoint.expedition()?Text.translatable("drmd.expedition.stage."+waypoint.objective()):label("babel."+waypoint.objective());
        var range=label("babel.range",Math.round(delta.length()),Math.round(Math.hypot(delta.x,delta.z)),
                altitude>0?"+"+altitude:Long.toString(altitude));
        int rangeWidth=textRenderer.getWidth(range);
        boolean wrap=textRenderer.getWidth(name)+rangeWidth+49>width;
        int strip=wrap?28:16;
        ctx.fill(9,46,width-9,46+strip,0xff171a30);
        ctx.fill(13,50,16,58,waypoint.color());
        ctx.drawTextWithShadow(textRenderer,name,21,50,waypoint.color());
        ctx.drawTextWithShadow(textRenderer,range,wrap?21:width-15-rangeWidth,wrap?62:50,0xe5defa);
        return strip;
    }

    /** Dated intel is not a live objective. Keep its coordinates available even beyond survey range. */
    private int reportStrip(DrawContext ctx,IntelSync.Pin pin,int top){
        var pos=pin.pos();
        var name=label(pin.source()?"report.source":"report.target");
        String coords="X "+pos.getX()+"  Y "+pos.getY()+"  Z "+pos.getZ();
        var delta=WireMapRenderer.destination(pos).subtract(client.player.getPos());
        long dy=Math.round(delta.y);
        var range=label("report.range",Math.round(delta.length()),dy>0?"+"+dy:Long.toString(dy));
        int x=14+textRenderer.getWidth(name)+11;
        int end=width-14-textRenderer.getWidth(range);
        boolean wrap=x+textRenderer.getWidth(coords)+8>end;
        int strip=wrap?26:14;
        ctx.fill(9,top,width-9,top+strip,0xff162822);
        ctx.drawTextWithShadow(textRenderer,name,14,top+3,Landmark.INTEL.color);
        ctx.drawTextWithShadow(textRenderer,coords,wrap?14:x,top+(wrap?15:3),0xdff8df);
        ctx.drawTextWithShadow(textRenderer,range,end,top+3,Landmark.INTEL.color);
        return strip;
    }

    private int chartLegend(DrawContext ctx,SubspaceSync.Chart chart,int top){
        ctx.fill(9,top,width-9,top+14,0xff10242e);
        int x=14;
        x=chartKey(ctx,x,top,chart.returnOpen()?"return":"closed",chart.returnOpen()?Landmark.RETURN.color:0xffff8d76);
        if(chart.cache()!=null)x=chartKey(ctx,x,top,"cache",Landmark.CACHE.color);
        if(chart.near()!=null && chart.far()!=null)chartKey(ctx,x,top,"pair",Landmark.A.color);
        return 14;
    }
    private int chartKey(DrawContext ctx,int x,int top,String key,int color){
        var text=label("chart."+key);
        ctx.drawTextWithShadow(textRenderer,text,x,top+3,color);
        return x+textRenderer.getWidth(text)+13;
    }

    private void legend(DrawContext ctx,int y){
        int x=15;
        boolean tactical=mode==2;
        for(int i=0;i<4;i++){
            int color=switch(i){
                case 0->tactical?0xffca57:0x59dbe9;
                case 1->tactical?0x6beeb6:0x558cff;
                case 2->tactical?0xff8070:0xffb656;
                default->tactical?0xb1beca:0xff8062;
            };
            var name=label((tactical?"contact":"kind")+i);
            ctx.fill(x,y+2,x+5,y+7,0xff000000|color);
            ctx.drawTextWithShadow(textRenderer,name,x+8,y,color);
            x+=textRenderer.getWidth(name)+16;
        }
    }
    private void right(DrawContext ctx,String label,int x,int y,int color){
        ctx.drawTextWithShadow(textRenderer,label,x-textRenderer.getWidth(label),y,color);
    }

    private final class Tab extends ButtonWidget {
        final int id;
        Tab(int x,int y,int w,Text label,PressAction action,int id){
            super(x,y,w,17,label,action,DEFAULT_NARRATION_SUPPLIER);
            this.id=id;
        }
        @Override protected void renderWidget(DrawContext ctx,int mx,int my,float delta){
            if(id==-2){active=mode==1;if(!active)return;}
            boolean selected=id==mode;
            int color=selected?0x66f1ea:!active?0x80959f:isSelected()?0xf9cc73:0xb0d9e4;
            ctx.fill(getX(),getY(),getRight(),getBottom(),selected?0xff15414e:0xff112935);
            ctx.fill(getX(),getBottom()-1,getRight(),getBottom(),0xff000000|color);
            ctx.drawCenteredTextWithShadow(textRenderer,getMessage(),getX()+getWidth()/2,getY()+5,color);
        }
    }
}
