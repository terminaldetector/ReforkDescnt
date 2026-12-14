package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.config.DescentConfig;
import net.minecraft.client.gui.tooltip.Tooltip;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** A read-only expedition log. Each check comes from its own server event. */
public final class SubspaceScreen extends Screen {
    private static final int PINK=0xff78c4, WHITE=0xeaf4ff, DIM=0x9eb5c7, GREEN=0x83efc0;
    private final InventoryScreen parent;
    private final ClientWorld source;
    private boolean returning;
    private int left,top,right,split;
    private ButtonWidget map,guide;

    public SubspaceScreen(InventoryScreen parent,ClientWorld world){
        super(label("title"));
        this.parent=parent;
        source=world;
    }

    private static Text label(String key){return Text.translatable("drmd.expedition."+key);}
    private static Text nav(String key,Object... args){return Text.translatable("drmd.babel.journal."+key,args);}
    private SubspaceSync.View view(){return SubspaceSync.current(source.getRegistryKey().getValue());}

    private static Text rasterLabel(){return label(DescentConfig.subspaceWireframe?"wire.on":"wire.off");}

    private static Text motionLabel(){return label(DescentConfig.subspaceCalm?"sky.still":"sky.moving");}

    @Override protected void init(){
        left=Math.max(8,(width-436)/2);
        right=width-left;
        split=(left+right)/2;
        top=(height-220)/2;
        var wire=addDrawableChild(ButtonWidget.builder(rasterLabel(),button->{
            if(!valid())return;
            DescentConfig.subspaceWireframe=!DescentConfig.subspaceWireframe;
            DescentConfig.save();
            button.setMessage(rasterLabel());
        }).dimensions(right-208,top+5,80,18).build());
        wire.setTooltip(Tooltip.of(label("wire.hint")));
        var motion=addDrawableChild(ButtonWidget.builder(motionLabel(),button->{
            if(!valid())return;
            DescentConfig.subspaceCalm=!DescentConfig.subspaceCalm;
            DescentConfig.save();
            button.setMessage(motionLabel());
        }).dimensions(right-113,top+29,107,16).build());
        motion.setTooltip(Tooltip.of(label("sky.hint")));
        map=addDrawableChild(ButtonWidget.builder(label("map"),button->{
            if(!valid()||!hasRoute(view()))return;
            returning=true;
            client.setScreen(new WireMapScreen(parent,source));
        }).dimensions(right-124,top+5,58,18).build());
        map.active=hasRoute(view());
        guide=addDrawableChild(ButtonWidget.builder(Text.translatable("container.drmd.supporter.objective.short"),button->{
            if(!canGuide(view()))return;
            com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking.send(
                    new com.terminaldetector.drmd.network.ModNetworking.ActionPayload("guide8"));
            close();
        }).dimensions(right-113,top+158,107,17).build());
        guide.setTooltip(Tooltip.of(Text.translatable("container.drmd.supporter.objective.hint")));
        guide.active=canGuide(view());
        addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.map.back"),b->close())
                .dimensions(right-64,top+5,58,18).build());
    }

    static boolean hasRoute(SubspaceSync.View v){
        return v.available()&&v.target()!=null&&v.objective()>=1&&v.objective()<=5;
    }
    private boolean canGuide(SubspaceSync.View v){
        if(!valid() || !hasRoute(v) || !parent.getScreenHandler().getCursorStack().isEmpty())return false;
        var p=client.player;
        return v.objective()==1?p.squaredDistanceTo(Vec3d.ofCenter(v.target()))<=48*48:
                SubspaceSync.inside(source.getRegistryKey().getValue(),p.getX(),p.getY(),p.getZ());
    }
    private boolean valid(){
        return client.player!=null&&client.world==source&&client.player.isAlive()
                &&client.player.currentScreenHandler==parent.getScreenHandler();
    }
    @Override public boolean shouldPause(){return false;}
    @Override public void tick(){
        if(!valid())client.setScreen(null);
        else if(!view().available())close();
    }
    @Override public void close(){
        returning=valid();
        client.setScreen(returning?parent:null);
    }
    @Override public void removed(){
        if(!returning)parent.removed();
        super.removed();
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(client.options.inventoryKey.matchesKey(key,scan)||DescentKeybinds.customize.matchesKey(key,scan)){
            close();
            return true;
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override public void renderBackground(DrawContext ctx,int mouseX,int mouseY,float delta){}
    @Override public void render(DrawContext ctx,int mx,int my,float delta){
        if(!valid())return;
        var state=view();
        map.active=hasRoute(state);
        guide.active=canGuide(state);
        int step=state.available()&&state.objective()>=1&&state.objective()<=7?state.objective():0;
        int accent=step==6?GREEN:step==7?0xff927a:PINK;
        ctx.fill(0,0,width,height,0xed061019);
        ctx.fill(left,top,right,top+220,0xff0d202c);
        ctx.fill(left,top,right,top+1,0xff000000|accent);
        ctx.fill(left,top+28,right,top+46,0xff183043);
        ctx.fill(split,top+46,right,top+156,0xff081923);
        ctx.fill(left,top+156,right,top+220,0xff172335);
        ctx.fill(left,top+156,left+2,top+220,0xff000000|accent);
        line(ctx,title,left+10,top+10,right-left-222,WHITE);
        line(ctx,label("journal"),left+10,top+33,split-left-20,DIM);
        line(ctx,label("route"),split+10,top+33,right-split-128,DIM);
        entry(ctx,1,state.entered(),step);
        entry(ctx,2,state.energy(),step);
        entry(ctx,3,state.defeated(),step);
        entry(ctx,4,state.claimed(),step);
        entry(ctx,5,state.returned(),step);
        course(ctx,state.target());
        int span=right-left-20;
        line(ctx,label("stage."+step),left+10,top+164,span-111,accent);
        int y=top+180;
        for(var part:textRenderer.wrapLines(label("hint."+step),span)){
            ctx.drawText(textRenderer,part,left+10,y,WHITE,false);
            y+=textRenderer.fontHeight+1;
        }
        super.render(ctx,mx,my,delta);
    }

    private void entry(DrawContext ctx,int number,boolean done,int step){
        int y=top+46+(number-1)*22;
        int color=done?GREEN:number==step?PINK:DIM;
        if(number==step)ctx.fill(left,y,split,y+22,0xff30213a);
        int x=left+10;
        ctx.fill(x,y+7,x+8,y+15,0xff000000|color);
        ctx.fill(x+1,y+8,x+7,y+14,0xff0d202c);
        if(done){
            for(int i=0;i<2;i++)ctx.fill(x+1+i,y+10+i,x+2+i,y+12+i,0xff000000|color);
            for(int i=0;i<4;i++)ctx.fill(x+3+i,y+12-i,x+4+i,y+14-i,0xff000000|color);
        }
        line(ctx,label("entry."+number),x+14,y+7,split-x-20,color);
    }

    private void course(DrawContext ctx,BlockPos target){
        int x=split+10,w=right-split-20;
        if(target==null){
            line(ctx,nav("none"),x,top+57,w,DIM);
            return;
        }
        Vec3d delta=Vec3d.ofBottomCenter(target).subtract(client.player.getPos());
        int dy=target.getY()-client.player.getBlockY();
        Text course;
        if(target.getX()==client.player.getBlockX()&&target.getZ()==client.player.getBlockZ()){
            course=nav(dy>0?"up":dy<0?"down":"here");
        }else{
            double bearing=Math.atan2(delta.x,-delta.z);
            int sector=(int)Math.round(bearing*4/Math.PI)&7;
            int degrees=Math.floorMod((int)Math.round(Math.toDegrees(bearing)),360);
            course=nav("bearing",nav("dir."+sector),degrees);
        }
        line(ctx,course,x,top+55,w,PINK);
        line(ctx,nav("range",Math.round(delta.length()),dy>0?"+"+dy:dy),x,top+72,w,WHITE);
        ctx.fill(x,top+89,right-10,top+90,0xff285260);
        boolean plot=DescentClientState.enabled && w>=118;
        int span=plot?w-53:w;
        line(ctx,Text.literal("X   "+target.getX()),x,top+99,span,WHITE);
        line(ctx,Text.literal("Y   "+target.getY()),x,top+117,span,WHITE);
        line(ctx,Text.literal("Z   "+target.getZ()),x,top+135,span,WHITE);
        if(plot) flightBearing(ctx,x+w-24,top+115,Vec3d.ofCenter(target).subtract(client.player.getEyePos()));
    }

    // Orthographic sight in the pilot's frame. A target exactly aft has
    // the same projection as one dead ahead, so always show the hemisphere.
    private void flightBearing(DrawContext ctx,int x,int y,Vec3d offset){
        if(offset.lengthSquared()<1e-6)return;
        var frame=ShipAttitudeClient.get();
        Vec3d unit=offset.normalize();
        boolean aft=unit.dotProduct(frame.forward())<0;
        int color=aft?PINK:GREEN;
        int u=x+(int)Math.round(15*unit.dotProduct(frame.right()));
        int v=y-(int)Math.round(15*unit.dotProduct(frame.up()));
        ctx.fill(x-18,y-18,x+19,y+19,0xff102c39);
        ctx.fill(x-17,y,x+18,y+1,0xff407687);
        ctx.fill(x,y-17,x+1,y+18,0xff407687);
        ctx.fill(u-2,v-2,u+3,v+3,0xff000000|color);
        line(ctx,label(aft?"behind":"ahead"),x-20,y+21,44,color);
    }

    private void line(DrawContext ctx,Text message,int x,int y,int span,int color){
        float scale=Math.min(1f,(float)span/Math.max(1,textRenderer.getWidth(message)));
        var matrices=ctx.getMatrices();
        matrices.push();
        matrices.translate(x,y,0);
        matrices.scale(scale,scale,1);
        ctx.drawText(textRenderer,message,0,0,color,false);
        matrices.pop();
    }
}
