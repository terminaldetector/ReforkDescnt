package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.network.BabelSync;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.RotationAxis;

/** Read-only mission display. Discovery, world power, personal repair and payout are independent. */
public final class BabelJournalScreen extends Screen {
    private static final int CYAN=0x65e6ef, AMBER=0xffc267, GREEN=0x83efc0, RED=0xff8a78;
    private static final int DIM=0x8eabb6, WHITE=0xdff5fc;
    private final InventoryScreen parent;
    private final ClientWorld source;
    private int left,top,right,bottom;
    private boolean returning;

    public BabelJournalScreen(InventoryScreen parent,ClientWorld world){
        super(label("title"));
        this.parent=parent;
        source=world;
    }

    private static Text label(String key,Object... args){
        return Text.translatable("drmd.babel.journal."+key,args);
    }

    @Override protected void init(){
        left=Math.max(8,(width-500)/2);
        right=width-left;
        top=Math.max(6,(height-292)/2);
        bottom=height-top;
        addDrawableChild(new BackButton(right-69,top+4));
    }

    private boolean valid(){
        return client.player!=null&&client.world==source&&client.player.isAlive()
                &&client.player.currentScreenHandler==parent.getScreenHandler();
    }

    @Override public boolean shouldPause(){return false;}
    @Override public void tick(){
        if(!valid())client.setScreen(null);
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
        BabelSync.View v=BabelSync.current(source.getRegistryKey().getValue());
        int step=v.available()&&v.objective()>=1&&v.objective()<=7?v.objective():0;
        int split=left+(right-left)*54/100;
        int rows=top+44,foot=bottom-54;
        ctx.fill(0,0,width,height,0xff061019);
        ctx.fill(left,top,right,bottom,0xff0d202c);
        ctx.fill(left,top,right,top+1,0xff57cdda);
        ctx.fill(left,top+25,right,top+26,0xff35606e);
        ctx.fill(left,top+26,right,rows,0xff122f3a);
        ctx.fill(split-1,top+26,split,foot,0xff285260);
        ctx.fill(split,rows,right,foot,0xff081923);
        fitted(ctx,title,left+10,top+9,right-left-88,WHITE,false);
        fitted(ctx,label("entries"),left+10,top+31,split-left-20,CYAN,false);
        fitted(ctx,label("nav"),split+10,top+31,right-split-20,CYAN,false);

        // A powered lift never ticks off the personal repair or grants a module in this view.
        row(ctx,split,rows,foot,0,"seen",String.valueOf(v.seen()),v.seen()?CYAN:DIM,v.available());
        row(ctx,split,rows,foot,1,"informed",String.valueOf(v.informed()),v.informed()?CYAN:DIM,v.available());
        row(ctx,split,rows,foot,2,"powered",step==6?"lost":String.valueOf(v.powered()),
                step==6?RED:v.powered()?GREEN:AMBER,v.available());
        row(ctx,split,rows,foot,3,"repaired",String.valueOf(v.repaired()),v.repaired()?GREEN:DIM,v.available());
        row(ctx,split,rows,foot,4,"claimed",v.claimed()?"true":step==4?"ready":"false",
                v.claimed()?GREEN:step==4?AMBER:DIM,v.available());

        navigation(ctx,split,rows,foot,v.available()?v.target():null);
        int color=step==0?DIM:step==5?GREEN:step==6?RED:AMBER;
        ctx.fill(left,foot,right,bottom,0xff112833);
        ctx.fill(left,foot,left+2,bottom,0xff000000|color);
        ctx.drawText(textRenderer,label(step==0?"offline":step==5?"done":"next"),left+10,foot+6,color,false);
        int space=right-left-20;
        var lines=textRenderer.wrapLines(label("objective."+step),space);
        int lineHeight=textRenderer.fontHeight+1;
        float scale=Math.min(1f,32f/Math.max(1,lineHeight*lines.size()));
        var matrices=ctx.getMatrices();
        matrices.push();
        matrices.translate(left+10,foot+18,0);
        matrices.scale(scale,scale,1);
        for(int i=0;i<lines.size();i++)ctx.drawText(textRenderer,lines.get(i),0,i*lineHeight,WHITE,false);
        matrices.pop();
        super.render(ctx,mx,my,delta);
    }

    private void row(DrawContext ctx,int split,int rows,int foot,int index,String name,String value,int color,boolean online){
        int y=rows+index*(foot-rows)/5;
        int end=rows+(index+1)*(foot-rows)/5;
        int center=(y+end)/2;
        if(!online)color=DIM;
        if((index&1)==0)ctx.fill(left,y,split-1,end,0xff0b1c28);
        int x=left+11;
        ctx.fill(x-2,center-2,x+3,center+3,0xff000000|color);
        if(color==DIM)ctx.fill(x-1,center-1,x+2,center+2,0xff0d202c);
        int span=split-left-28;
        fitted(ctx,label(name),left+20,center-9,span,DIM,false);
        fitted(ctx,label(online?name+"."+value:"unknown"),left+20,center+1,span,color==DIM?WHITE:color,false);
    }

    private void navigation(DrawContext ctx,int split,int rows,int foot,BlockPos target){
        int span=right-split-12,cx=(split+right)/2;
        int radarBottom=foot-(target==null?20:39);
        int cy=(rows+radarBottom)/2;
        int r=Math.min((span-28)/2,(radarBottom-rows-28)/2);
        if(r>=10){
            ctx.fill(cx-r,cy,cx+r+1,cy+1,0xff214453);
            ctx.fill(cx,cy-r,cx+1,cy+r+1,0xff214453);
            for(int i=0;i<32;i++){
                double angle=i*Math.PI/16;
                int x=cx+(int)Math.round(Math.sin(angle)*r);
                int y=cy-(int)Math.round(Math.cos(angle)*r);
                ctx.fill(x,y,x+1,y+1,(i&3)==0?0xff67bfcc:0xff346376);
                if((i&7)==0){
                    int tx=cx+(int)Math.round(Math.sin(angle)*(r+8));
                    int ty=cy-(int)Math.round(Math.cos(angle)*(r+8));
                    ctx.drawCenteredTextWithShadow(textRenderer,label("dir."+(i/4)),tx,ty-4,i==0?WHITE:DIM);
                }
            }
            // North is fixed. The cyan marker follows the ship's true projected heading in 6DoF.
            Vec3d forward=DescentClientState.attitudeValid?ShipAttitudeClient.get().forward():client.player.getRotationVec(1);
            if(forward.horizontalLengthSquared()>.0001){
                var matrices=ctx.getMatrices();
                matrices.push();
                matrices.translate(cx+.5f,cy+.5f,0);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotation((float)Math.atan2(forward.x,-forward.z)));
                for(int j=0;j<4;j++)ctx.fill(-j,j*2-5,j+1,j*2-3,0xff65e6ef);
                matrices.pop();
            }else ctx.fill(cx-2,cy-2,cx+3,cy+3,0xff65e6ef);
        }
        if(target==null){
            fitted(ctx,label("none"),cx,foot-15,span,DIM,true);
            return;
        }

        Vec3d offset=Vec3d.ofCenter(target).subtract(client.player.getPos());
        int dy=target.getY()-client.player.getBlockY();
        Text course;
        if(client.player.getBlockX()==target.getX()&&client.player.getBlockZ()==target.getZ()){
            course=label(dy>0?"up":dy<0?"down":"here");
        }else{
            double bearing=Math.atan2(offset.x,-offset.z);
            int degrees=Math.floorMod((int)Math.round(Math.toDegrees(bearing)),360);
            int sector=(int)Math.round(bearing*4/Math.PI)&7;
            course=label("bearing",label("dir."+sector),degrees);
            if(r>=10){
                int dx=(int)Math.round(Math.sin(bearing)*(r-2)),dz=-(int)Math.round(Math.cos(bearing)*(r-2));
                for(int i=-3;i<=3;i++){
                    int w=3-Math.abs(i);
                    ctx.fill(cx+dx-w,cy+dz+i,cx+dx+w+1,cy+dz+i+1,0xffffc267);
                }
            }
        }
        fitted(ctx,course,cx,foot-36,span,AMBER,true);
        fitted(ctx,label("range",Math.round(offset.length()),dy>0?"+"+dy:dy),cx,foot-24,span,WHITE,true);
        String coordinates="X "+target.getX()+"  Y "+target.getY()+"  Z "+target.getZ();
        fitted(ctx,Text.literal(coordinates),cx,foot-12,span,DIM,true);
    }

    private void fitted(DrawContext ctx,Text message,int x,int y,int span,int color,boolean centered){
        int length=textRenderer.getWidth(message);
        float scale=Math.min(1f,(float)span/Math.max(1,length));
        var matrices=ctx.getMatrices();
        matrices.push();
        matrices.translate(x,y,0);
        matrices.scale(scale,scale,1);
        ctx.drawText(textRenderer,message,centered?-length/2:0,0,color,false);
        matrices.pop();
    }

    private final class BackButton extends ButtonWidget {
        BackButton(int x,int y){
            super(x,y,65,17,Text.translatable("drmd.map.back"),b->BabelJournalScreen.this.close(),DEFAULT_NARRATION_SUPPLIER);
        }
        @Override protected void renderWidget(DrawContext ctx,int mx,int my,float delta){
            int color=isSelected()?AMBER:CYAN;
            ctx.fill(getX(),getY(),getRight(),getBottom(),isSelected()?0xff2b4450:0xff143440);
            ctx.fill(getX(),getBottom()-1,getRight(),getBottom(),0xff000000|color);
            ctx.drawCenteredTextWithShadow(textRenderer,getMessage(),getX()+getWidth()/2,getY()+5,color);
        }
    }
}
