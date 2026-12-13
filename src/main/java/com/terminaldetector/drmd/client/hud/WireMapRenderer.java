package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.entity.SupporterEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Orthographic survey view. Flight attitude rotates only the pilot glyph.
 * Geometry is relative to the survey origin even at very large world coordinates. */
public final class WireMapRenderer {
    private static final int RANGE=24, HALF_HEIGHT=12, DEPTH_BINS=32;
    private static final int CYAN=0x59dbe9, WATER=0x558cff, INDUSTRY=0xffb656, BODY=0xff8062;
    private static final int BLACK=0xff05121f, WHITE=0xffefffff;
    private static final int MAX_CONTACTS=96;
    private final List<LivingEntity> contacts=new ArrayList<>(MAX_CONTACTS);
    private final int[] heads=new int[DEPTH_BINS];
    private int[] next=new int[2048];
    private long contactTick=Long.MIN_VALUE;
    private Vec3d contactOrigin;

    public WireMapRenderer() {}

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode) {
        if(width<8 || height<8 || mc.player==null || mc.world==null || survey.origin()==null
                || !Float.isFinite(yaw) || !Float.isFinite(pitch) || !(zoom>0) || !Float.isFinite(zoom))return;
        Vec3d origin=survey.progress()==0 ? mc.player.getPos() : survey.origin();
        if(mode==2)collect(mc,origin);
        ctx.draw();
        ctx.enableScissor(left,top,left+width,top+height);
        try {
            var view=new View(ctx,left,top,width,height,yaw,pitch,zoom,slice,mode);
            view.grid();
            drawEdges(view,survey.edges());
            if(mode==2) {
                for(var actor:contacts) {
                    if(actor.isRemoved() || actor.getWorld()!=mc.world || !actor.isAlive()
                            || actor.isSpectator() || actor.isInvisibleTo(mc.player))continue;
                    float x=(float)(actor.getX()-origin.x);
                    float y=(float)(actor.getY()-origin.y);
                    float z=(float)(actor.getZ()-origin.z);
                    if(Math.abs(x)>RANGE || Math.abs(z)>RANGE || Math.abs(y)>HALF_HEIGHT || y>slice)continue;
                    view.contact(x,y,z,actor);
                }
            }
            Vec3d aim=DescentClientState.attitudeValid ? ShipAttitudeClient.get().forward() : mc.player.getRotationVec(1);
            view.pilot(mc.player.getPos().subtract(origin),aim);
            ctx.draw();
        } finally {
            ctx.disableScissor();
        }
    }

    /** A bounded query of the client's entity sections, once per tick, never a request to the server. */
    private void collect(MinecraftClient mc,Vec3d origin) {
        long now=mc.world.getTime();
        if(now==contactTick && origin.equals(contactOrigin)
                && (contacts.isEmpty() || contacts.getFirst().getWorld()==mc.world))return;
        contactTick=now;contactOrigin=origin;
        contacts.clear();
        mc.world.collectEntitiesByType(TypeFilter.instanceOf(LivingEntity.class),
                new Box(origin,origin).expand(RANGE,HALF_HEIGHT,RANGE),
                e -> e!=mc.player && (e instanceof MobEntity || e instanceof PlayerEntity)
                        && e.isAlive() && !e.isSpectator() && !e.isInvisibleTo(mc.player),
                contacts,MAX_CONTACTS);
    }

    /** Back-to-front quantised depth, no per-edge objects or comparator sort. */
    private void drawEdges(View v,List<WireMapSurvey.Segment> edges) {
        if(next.length<edges.size())next=new int[edges.size()];
        Arrays.fill(heads,-1);
        for(int i=edges.size()-1;i>=0;i--){
            var s=edges.get(i);
            if(s.y1()>v.slice && s.y2()>v.slice)continue;
            float depth=v.depth(s.x1()+s.x2(),s.y1()+s.y2(),s.z1()+s.z2())*.5f;
            int bin=MathHelper.clamp((int)(DEPTH_BINS*.5f+depth*.45f),0,DEPTH_BINS-1);
            next[i]=heads[bin];heads[bin]=i;
        }
        for(int b=0;b<DEPTH_BINS;b++)for(int i=heads[b];i>=0;i=next[i])
            v.edge(edges.get(i),b/(float)(DEPTH_BINS-1));
    }

    /** All strokes share one GUI buffer. Endpoints are projected before extrusion
     * so zoom and short vertical edges never create camera-dependent line widths. */
    private static final class View {
        final VertexConsumer out;
        final Matrix4f matrix;
        final float left,top,right,bottom,cx,cy,scale,sinYaw,cosYaw,sinPitch,cosPitch,floor;
        final int slice,mode;

        View(DrawContext ctx,int left,int top,int width,int height,float yaw,float pitch,float zoom,int slice,int mode) {
            out=ctx.getVertexConsumers().getBuffer(RenderLayer.getGui());
            matrix=ctx.getMatrices().peek().getPositionMatrix();
            this.left=left;this.top=top;this.right=left+width;this.bottom=top+height;
            cx=left+width*.5f;cy=top+height*.5f;
            this.slice=slice;this.mode=mode;
            sinYaw=(float)Math.sin(Math.toRadians(yaw));cosYaw=(float)Math.cos(Math.toRadians(yaw));
            sinPitch=(float)Math.sin(Math.toRadians(pitch));cosPitch=(float)Math.cos(Math.toRadians(pitch));
            // Fit the diagonal for any yaw so the map cannot pump while orbiting.
            float diameter=2*RANGE*1.414214f;
            float vertical=diameter*Math.abs(sinPitch)+2*HALF_HEIGHT*Math.abs(cosPitch);
            scale=.94f*zoom*Math.min(width/diameter,height/vertical);
            floor=Math.min(-HALF_HEIGHT,slice);
        }

        // At pitch 90 and yaw 0 north (-Z) is up. At pitch 0 positive Y is up.
        float horizontal(float x,float z){return cosYaw*x-sinYaw*z;}
        float vertical(float x,float y,float z){return sinPitch*(sinYaw*x+cosYaw*z)-cosPitch*y;}
        float depth(float x,float y,float z){return cosPitch*(sinYaw*x+cosYaw*z)+sinPitch*y;}
        float sx(float x,float z){return cx+scale*horizontal(x,z);}
        float sy(float x,float y,float z){return cy+scale*vertical(x,y,z);}

        void grid(){
            for(int i=-RANGE;i<=RANGE;i+=4){
                int col=i==0?0x85417e90:i%12==0?0x60366b82:0x442f5f76;
                world(i,floor,-RANGE,i,floor,RANGE,.65f,col);
                world(-RANGE,floor,i,RANGE,floor,i,.65f,col);
            }
            // Base-to-ceiling rulers at corners. No opaque faces hiding the cave interior.
            float roof=Math.min(HALF_HEIGHT,slice);
            if(Math.abs(cosPitch)>.1f)for(int x=-RANGE;x<=RANGE;x+=2*RANGE)for(int z=-RANGE;z<=RANGE;z+=2*RANGE){
                world(x,floor,z,x,roof,z,.65f,0x6142778b);
                for(float y=floor;y<=roof;y+=4)
                    world(x,y,z,x*.952f,y,z,.82f,0x95478091);
            }
            if(slice!=Integer.MAX_VALUE)for(int i=-RANGE;i<RANGE;i+=4)for(int sign=-1;sign<=1;sign+=2){
                int bound=sign*RANGE;
                world(bound,roof,i,bound,roof,i+2,.85f,0x9c60bdce);
                world(i,roof,bound,i+2,roof,bound,.85f,0x9c60bdce);
            }
        }

        void edge(WireMapSurvey.Segment s,float near){
            float x=s.x1(),y=s.y1(),z=s.z1(),u=s.x2(),v=s.y2(),w=s.z2();
            boolean cut=y>slice || v>slice;
            if(cut){
                float fraction=(slice-y)/(v-y);
                float clippedX=x+(u-x)*fraction,clippedZ=z+(w-z)*fraction;
                if(y>slice){x=clippedX;y=slice;z=clippedZ;}
                else {u=clippedX;v=slice;w=clippedZ;}
            }
            int rgb=switch(s.kind()){
                case 2 -> WATER;
                case 3 -> INDUSTRY;
                case 4 -> BODY;
                default -> CYAN;
            };
            float width=s.kind()>=3?1.12f:.79f;
            float alpha=72+near*160;
            boolean rim=slice!=Integer.MAX_VALUE && Math.max(y,v)>=slice-.04f;
            if(mode==1){
                if(slice!=Integer.MAX_VALUE){
                    float separation=Math.max(0,slice-Math.max(y,v));
                    alpha*=Math.max(.16f,1-separation*.2f);
                } else {
                    // With no cut selected the pilot's horizontal deck is the focus.
                    float delta=Math.max(0,Math.min(y,v))-Math.min(0,Math.max(y,v));
                    alpha*=Math.max(.18f,1-delta*.11f);
                }
            } else if(mode==2)alpha*=.62f;
            if(rim){
                if(s.kind()==1)rgb=0xd4fbff;
                alpha=232;width=1.12f;
            }
            world(x,y,z,u,v,w,width,((int)alpha<<24)|rgb);
            if(cut){
                float px=y==slice?sx(x,z):sx(u,w);
                float py=y==slice?sy(x,y,z):sy(u,v,w);
                line(px-1,py,px+1,py,1.8f,0xffd4fbff);
            }
        }

        void world(float x,float y,float z,float u,float v,float w,float width,int color){
            line(sx(x,z),sy(x,y,z),sx(u,w),sy(u,v,w),width,color);
        }
        void line(float x,float y,float u,float v,float width,int color){
            if((x<left-2&&u<left-2)||(x>right+2&&u>right+2)||(y<top-2&&v<top-2)||(y>bottom+2&&v>bottom+2))return;
            float dx=u-x,dy=v-y,len=dx*dx+dy*dy;
            if(!(len>1e-5f))return;
            float f=width*.5f/(float)Math.sqrt(len),nx=-dy*f,ny=dx*f;
            out.vertex(matrix,x-nx,y-ny,0).color(color);
            out.vertex(matrix,x+nx,y+ny,0).color(color);
            out.vertex(matrix,u+nx,v+ny,0).color(color);
            out.vertex(matrix,u-nx,v-ny,0).color(color);
        }
        void outline(float x,float y,float u,float v,int color){
            line(x,y,u,v,3,BLACK);
            line(x,y,u,v,1.35f,color);
        }
        void contact(float x,float y,float z,LivingEntity actor){
            float px=sx(x,z),py=sy(x,y,z);
            boolean helper=actor instanceof SupporterEntity,player=actor instanceof PlayerEntity;
            boolean hostile=actor instanceof HostileEntity;
            int color=helper?0xffffda4c:player?0xff64ffb7:hostile?0xffff665c:0xffa4bac8;
            float r=helper?3.7f:hostile||player?3:2;
            if(Math.abs(cosPitch)>.2f)line(px,py,px,sy(x,floor,z),.75f,0x65000000|(color&0xffffff));
            if(hostile){
                outline(px-r,py+r,px,py-r,color);
                outline(px,py-r,px+r,py+r,color);
                outline(px+r,py+r,px-r,py+r,color);
            } else if(player){
                outline(px-r,py-r,px+r,py-r,color);
                outline(px+r,py-r,px+r,py+r,color);
                outline(px+r,py+r,px-r,py+r,color);
                outline(px-r,py+r,px-r,py-r,color);
            } else {
                outline(px,py-r,px+r,py,color);
                outline(px+r,py,px,py+r,color);
                outline(px,py+r,px-r,py,color);
                outline(px-r,py,px,py-r,color);
                if(helper)line(px-1,py,px+1,py,2,color);
            }
        }
        void pilot(Vec3d pos,Vec3d aim) {
            float x=(float)pos.x,y=(float)pos.y,z=(float)pos.z;
            float px=sx(x,z),py=sy(x,y,z);
            // The pilot is a navigation reference even when cutting below their altitude.
            boolean above=y>slice;
            float onPlane=sy(x,above?slice:floor,z);
            line(px,py,px,onPlane,1,above?0x9cffffff:0x905aeaff);
            for(int i=0;i<16;i++){
                double a=i*Math.PI/8,b=a+Math.PI/8;
                if(above && i%2==1)continue;
                outline(px+5*(float)Math.cos(a),py+5*(float)Math.sin(a),
                    px+5*(float)Math.cos(b),py+5*(float)Math.sin(b),0xff50f6ff);
            }
            float dx=horizontal((float)aim.x,(float)aim.z);
            float dy=vertical((float)aim.x,(float)aim.y,(float)aim.z);
            float len=(float)Math.sqrt(dx*dx+dy*dy);
            if(len<.08f){
                if(depth((float)aim.x,(float)aim.y,(float)aim.z)>0)line(px-1.6f,py,px+1.6f,py,3.2f,WHITE);
                else {
                    outline(px-2,py-2,px+2,py+2,WHITE);
                    outline(px+2,py-2,px-2,py+2,WHITE);
                }
                return;
            }
            dx/=len;dy/=len;
            float tipX=px+dx*11,tipY=py+dy*11;
            outline(px-dx*2,py-dy*2,tipX,tipY,WHITE);
            outline(tipX,tipY,tipX-4*dx+3*dy,tipY-4*dy-3*dx,WHITE);
            outline(tipX,tipY,tipX-4*dx-3*dy,tipY-4*dy+3*dx,WHITE);
        }
    }
}
