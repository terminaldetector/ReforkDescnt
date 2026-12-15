package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.entity.SupporterEntity;
import com.terminaldetector.drmd.network.SubspaceSync;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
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
    // Reuse hit targets along with the bounded entity query. Sorting and
    // drawing must agree about which contact is under a projected marker.
    private final int[] hitIndices = new int[MAX_CONTACTS];
    private final float[] hitX = new float[MAX_CONTACTS], hitY = new float[MAX_CONTACTS];
    private int hits;
    private final int[] heads=new int[DEPTH_BINS];
    private int[] next=new int[2048];
    private long contactTick=Long.MIN_VALUE;
    private Vec3d contactOrigin;

    /** Both mission and contact coordinates use the pilot's foot plane. */
    public static Vec3d destination(BlockPos target) {
        return Vec3d.ofBottomCenter(target);
    }

    /** The server nominates a destination. Its presence does not imply a loaded terrain sample. */
    public record Waypoint(Vec3d target,int objective,boolean expedition) {
        public Waypoint(Vec3d target,int objective){this(target,objective,false);}
        public int color(){return expedition?0xffff78c4:objective==5?0xffab98c5:objective==6?0xffff8cdb:0xffdc9dff;}
    }

    /** Small local markers. Only A and B form a link. No line crosses the void between them. */
    public enum Landmark {
        RETURN("R",0xff68ffd1), CACHE("C",0xffffdc72), A("A",0xffcf9bff), B("B",0xffcf9bff),
        MIRRORS("M",0xff7adeff), INTEL("?",0xffbaf980);
        public final String code;
        public final int color;
        Landmark(String code,int color){this.code=code;this.color=color;}
        public BlockPos at(SubspaceSync.Chart chart) {
            return switch(this) {
                case RETURN -> chart.returnOpen()?chart.exit():null;
                case CACHE -> chart.cache();
                case A -> chart.far()!=null?chart.near():null;
                case B -> chart.near()!=null?chart.far():null;
                case MIRRORS -> chart.alcove();
                case INTEL -> null; // A historical report is never sourced from the live chart.
            };
        }
    }
    private static final Landmark[] MARKS=Landmark.values();
    private record Pin(Landmark mark,int x,int y){}
    private final List<Pin> pins=new ArrayList<>(5);

    public Landmark hovered(int mx,int my){
        for(var pin:pins)if(Math.abs(mx-pin.x)<=6 && Math.abs(my-pin.y)<=6)return pin.mark;
        return null;
    }

    public LivingEntity hoveredContact(int mx, int my) {
        int nearest = -1;
        float best = 36;
        for (int i = 0; i < hits; i++) {
            float dx = mx - hitX[i], dy = my - hitY[i];
            float distance = dx*dx + dy*dy;
            if (distance <= best) {
                nearest = hitIndices[i];
                best = distance;
            }
        }
        return nearest < 0 ? null : contacts.get(nearest);
    }

    public WireMapRenderer() {}

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode) {
        draw(ctx,mc,survey,left,top,width,height,yaw,pitch,zoom,slice,mode,null);
    }

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode,Waypoint waypoint) {
        draw(ctx,mc,survey,left,top,width,height,yaw,pitch,zoom,slice,mode,waypoint,null);
    }

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode,Waypoint waypoint,SubspaceSync.Chart chart) {
        draw(ctx,mc,survey,left,top,width,height,yaw,pitch,zoom,slice,mode,waypoint,chart,null);
    }

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode,Waypoint waypoint,SubspaceSync.Chart chart,
                     BlockPos intel) {
        draw(ctx,mc,survey,left,top,width,height,yaw,pitch,zoom,slice,mode,waypoint,chart,intel,1f);
    }

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode,Waypoint waypoint,SubspaceSync.Chart chart,
                     BlockPos intel,float delta) {
        if(mc.player==null)return;
        Vec3d aim=DescentClientState.attitudeValid ? ShipAttitudeClient.get().forward() : mc.player.getRotationVec(delta);
        draw(ctx,mc,survey,left,top,width,height,yaw,pitch,zoom,slice,mode,waypoint,chart,intel,delta,
                mc.player.getLerpedPos(delta),aim);
    }

    public void draw(DrawContext ctx,MinecraftClient mc,WireMapSurvey survey,int left,int top,int width,int height,
                     float yaw,float pitch,float zoom,int slice,int mode,Waypoint waypoint,SubspaceSync.Chart chart,
                     BlockPos intel,float delta,Vec3d eye,Vec3d aim) {
        pins.clear();
        hits=0;
        if(width<8 || height<8 || mc.player==null || mc.world==null || survey.origin()==null
                || !Float.isFinite(yaw) || !Float.isFinite(pitch) || !(zoom>0) || !Float.isFinite(zoom))return;
        Vec3d origin=survey.progress()==0 ? eye : survey.origin();
        Vec3d pilot=eye.subtract(origin);
        if(mode==2)collect(mc,origin);
        ctx.draw();
        ctx.enableScissor(left,top,left+width,top+height);
        try {
            var view=new View(ctx,left,top,width,height,yaw,pitch,zoom,slice,mode,pilot);
            view.grid(origin);
            drawEdges(view,survey.edges());
            if(mode==2) {
                for(int index=0;index<contacts.size() && hits<MAX_CONTACTS;index++) {
                    var actor=contacts.get(index);
                    if(actor.isRemoved() || actor.getWorld()!=mc.world || !actor.isAlive()
                            || actor.isSpectator() || actor.isInvisibleTo(mc.player))continue;
                    var point=actor.getLerpedPos(delta);
                    float x=(float)(point.x-origin.x);
                    float y=(float)(point.y-origin.y);
                    float z=(float)(point.z-origin.z);
                    if(Math.abs(x)>RANGE || Math.abs(z)>RANGE || Math.abs(y)>HALF_HEIGHT || y>slice)continue;
                    float px=view.sx(x,z), py=view.sy(x,y,z);
                    if(px<left || py<top || px>=left+width || py>=top+height)continue;
                    hitIndices[hits]=index;
                    hitX[hits]=px;
                    hitY[hits++]=py;
                    view.contact(px,py,x,y,z,actor);
                }
            }
            if(waypoint!=null)view.waypoint(pilot,waypoint.target().subtract(origin),waypoint);
            if(chart!=null && chart.alcove()!=null)
                view.mirrorWalls(chart,Vec3d.ofCenter(chart.alcove()).subtract(origin));
            if(chart!=null && width>=64 && height>=48)for(var mark:MARKS) {
                var pos=mark.at(chart);
                if(pos!=null)view.landmark(mark,Vec3d.ofCenter(pos).subtract(origin),pilot,pins);
            }
            // Place the optional report last so it can never evict a live marker.
            if(intel!=null && width>=64 && height>=48)
                view.landmark(Landmark.INTEL,destination(intel).subtract(origin),pilot,pins);
            view.pilot(pilot,aim);
            ctx.draw();
            // Text switches render layers. Finish all line vertices before painting badges.
            for(var pin:pins) {
                int x=pin.x,y=pin.y;
                ctx.fill(x-6,y-6,x+6,y+6,BLACK);
                ctx.fill(x-6,y+5,x+6,y+6,pin.mark.color);
                ctx.drawCenteredTextWithShadow(mc.textRenderer,pin.mark.code,x,y-4,pin.mark.color);
            }
            if(!pins.isEmpty())ctx.draw();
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
            float depth=v.depth((s.x1()+s.x2())*.5f-v.focusX,(s.y1()+s.y2())*.5f-v.focusY,
                    (s.z1()+s.z2())*.5f-v.focusZ);
            int bin=MathHelper.clamp((int)(DEPTH_BINS*.5f+depth*.45f),0,DEPTH_BINS-1);
            next[i]=heads[bin];heads[bin]=i;
        }
        for(int b=0;b<DEPTH_BINS;b++)for(int i=heads[b];i>=0;i=next[i])
            v.edge(edges.get(i),b/(float)(DEPTH_BINS-1));
    }

    /** Keep the pilot at a stable screen point even at maximum zoom. The
     * survey origin still owns the grid and the absolute height of its cut. */
    static class Projection {
        final float left,top,right,bottom,cx,cy,scale,sinYaw,cosYaw,sinPitch,cosPitch;
        final float focusX,focusY,focusZ;

        Projection(int left,int top,int width,int height,float yaw,float pitch,float zoom,Vec3d pilot) {
            this.left=left;this.top=top;this.right=left+width;this.bottom=top+height;
            cx=left+width*.5f;cy=top+height*.5f;
            focusX=(float)pilot.x;focusY=(float)pilot.y;focusZ=(float)pilot.z;
            sinYaw=(float)Math.sin(Math.toRadians(yaw));cosYaw=(float)Math.cos(Math.toRadians(yaw));
            sinPitch=(float)Math.sin(Math.toRadians(pitch));cosPitch=(float)Math.cos(Math.toRadians(pitch));
            float diameter=2*RANGE*1.414214f;
            float vertical=diameter*Math.abs(sinPitch)+2*HALF_HEIGHT*Math.abs(cosPitch);
            scale=.94f*zoom*Math.min(width/diameter,height/vertical);
        }

        // Match neighbouring surveys to the same four-block world grid.
        static int firstGrid(int origin) { return -RANGE+Math.floorMod(RANGE-origin,4); }

        // Transform points relative to the pilot, vectors such as flight aim only by rotation.
        float horizontal(float x,float z){return cosYaw*x-sinYaw*z;}
        float vertical(float x,float y,float z){return sinPitch*(sinYaw*x+cosYaw*z)-cosPitch*y;}
        float depth(float x,float y,float z){return cosPitch*(sinYaw*x+cosYaw*z)+sinPitch*y;}
        float sx(float x,float z){return cx+scale*horizontal(x-focusX,z-focusZ);}
        float sy(float x,float y,float z){return cy+scale*vertical(x-focusX,y-focusY,z-focusZ);}
    }

    /** All strokes share one GUI buffer. Endpoints are projected before extrusion
     * so zoom and short vertical edges never create camera-dependent line widths. */
    private static final class View extends Projection {
        final VertexConsumer out;
        final Matrix4f matrix;
        final float floor;
        final int slice,mode;
        float goalX=Float.NaN,goalY=Float.NaN;

        View(DrawContext ctx,int left,int top,int width,int height,float yaw,float pitch,float zoom,int slice,int mode,Vec3d pilot) {
            super(left,top,width,height,yaw,pitch,zoom,pilot);
            out=ctx.getVertexConsumers().getBuffer(RenderLayer.getGui());
            matrix=ctx.getMatrices().peek().getPositionMatrix();
            this.slice=slice;this.mode=mode;
            floor=Math.min(-HALF_HEIGHT,slice);
        }

        void grid(Vec3d origin){
            int x0=MathHelper.floor(origin.x), z0=MathHelper.floor(origin.z);
            for(int i=firstGrid(x0);i<=RANGE;i+=4)
                world(i,floor,-RANGE,i,floor,RANGE,.65f,(x0+i)%12==0?0x85417e90:0x442f5f76);
            for(int i=firstGrid(z0);i<=RANGE;i+=4)
                world(-RANGE,floor,i,RANGE,floor,i,.65f,(z0+i)%12==0?0x85417e90:0x442f5f76);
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
        void contact(float px,float py,float x,float y,float z,LivingEntity actor){
            boolean helper=actor instanceof SupporterEntity,player=actor instanceof PlayerEntity;
            boolean hostile=actor instanceof HostileEntity;
            int color=helper?0xffffda4c:player?0xff64ffb7:hostile?0xffff665c:0xffa4bac8;
            float r=helper?3.7f:hostile||player?3:2;
            float dy=y-focusY;
            if(Math.abs(cosPitch)>.2f)line(px,py,px,sy(x,focusY,z),.75f,0x85000000|(color&0xffffff));
            // In plan view the height line collapses. Preserve signed altitude.
            if(Math.abs(dy)>=1.5f) {
                float sign=dy>0?-1:1;
                float tip=py+sign*(r+4);
                outline(px-2,tip-sign*2,px,tip,color);
                outline(px+2,tip-sign*2,px,tip,color);
            }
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
        // Three inner planes of the real 5x5 walls. Keep the open approach
        // visible in top view and cut each outline at the active Y slice.
        void mirrorWalls(SubspaceSync.Chart chart,Vec3d centre){
            float x=(float)centre.x,y=(float)centre.y,z=(float)centre.z;
            float lo=y-2.5f,hi=Math.min(slice,y+2.5f);
            if(hi<lo)return;
            for(int wall=1;wall<=4;wall<<=1){
                if((chart.liveWalls()&wall)==0)continue;
                int color=(chart.scannedWalls()&wall)!=0?0xff87efae:0xffffb661;
                float ax=x+(wall==2?2.5f:-2.5f),bx=x+(wall==1?-2.5f:2.5f);
                float az=z+(wall==4?2.5f:-2.5f),bz=z+2.5f;
                world(ax,lo,az,bx,lo,bz,1.5f,color);
                world(ax,hi,az,bx,hi,bz,1.5f,color);
                world(ax,lo,az,ax,hi,az,1,color);
                world(bx,lo,bz,bx,hi,bz,1,color);
            }
        }

        void landmark(Landmark mark,Vec3d pos,Vec3d pilot,List<Pin> pins){
            float x=(float)pos.x,y=(float)pos.y,z=(float)pos.z;
            boolean report=mark==Landmark.INTEL;
            if(y>slice && !report)return;
            float tx=sx(x,z),ty=sy(x,y,z);
            float px=sx((float)pilot.x,(float)pilot.z),py=sy((float)pilot.x,(float)pilot.y,(float)pilot.z);
            // Only local samples get a physical outline. Remote marks keep their bearing at the edge.
            boolean local=tx>=left+7 && tx<=right-7 && ty>=top+7 && ty<=bottom-7;
            if(report && (Math.abs(x)>RANGE || Math.abs(z)>RANGE || Math.abs(y)>HALF_HEIGHT || !local)) {
                // A distant report must retain its bearing even in top view, or when zoomed out.
                var ray=edgeRay(pos.subtract(pilot),px,py,9);
                tx=ray.x;ty=ray.y;
                if(!nearGoal(tx,ty))arrow(ray,1,mark.color);
            } else if(local) {
                if(mark!=Landmark.CACHE && mark!=Landmark.MIRRORS && !report){
                    float r=(float)PortalPanelBlock.HALF_SPAN;
                    float roof=Math.min(slice,y+r);
                    int tint=0xb0000000|(mark.color&0xffffff);
                    world(x-r,y-r,z,x+r,y-r,z,1,tint);
                    world(x-r,roof,z,x+r,roof,z,1,tint);
                    for(int side=-1;side<=1;side+=2)
                        world(x+r*side,y-r,z,x+r*side,roof,z,1,tint);
                }
                if(slice==Integer.MAX_VALUE && !report)line(tx,ty,tx,sy(x,floor,z),.7f,0x55000000|(mark.color&0xffffff));
                if(!report || !nearGoal(tx,ty))line(tx-1,ty,tx+1,ty,2,mark.color);
            } else {
                float ratio=Math.max(Math.abs(tx-cx)/(cx-left-7),Math.abs(ty-cy)/(cy-top-7));
                tx=cx+(tx-cx)/ratio;
                ty=cy+(ty-cy)/ratio;
            }
            int bx=Math.round(MathHelper.clamp(tx+(tx<cx?11:-11),left+7,right-7));
            int by=Math.round(MathHelper.clamp(ty-9,top+7,bottom-7));
            // Keep labels clear of the pilot and of one another at high zoom or near a gate.
            for(int i=0;i<(report?60:20);i++){
                if(i==20 || i==40)bx=Math.round(MathHelper.clamp(tx+(i==20?22:-22),left+7,right-7));
                int row=by+((i%20+1)/2)*(i%2==0?-14:14);
                if(mode==1 && row<top+21 && bx>right-75)continue;
                if(row<top+7 || row>bottom-7 || Math.abs(px-bx)<15 && Math.abs(py-row)<15)continue;
                if(Math.abs(goalX-bx)<15 && Math.abs(goalY-row)<15)continue;
                boolean blocked=false;
                for(var pin:pins)if(Math.abs(bx-pin.x)<13 && Math.abs(row-pin.y)<13){blocked=true;break;}
                if(blocked)continue;
                // A note may point to exactly the live objective. Leave that glyph unobstructed.
                if(!report || !nearGoal(tx,ty))outline(tx,ty,bx,row,mark.color);
                pins.add(new Pin(mark,bx,row));
                return;
            }
        }

        private boolean nearGoal(float x,float y){
            return Math.abs(x-goalX)<13 && Math.abs(y-goalY)<13;
        }

        void waypoint(Vec3d pilot,Vec3d target,Waypoint mark){
            // Preserve the sub-block delta before casting anything to GUI floats.
            var delta=target.subtract(pilot);
            double distance=delta.length();
            if(!Double.isFinite(distance))return;
            int color=mark.color();
            float x=(float)target.x,y=(float)target.y,z=(float)target.z;
            float px=sx((float)pilot.x,(float)pilot.z),py=sy((float)pilot.x,(float)pilot.y,(float)pilot.z);
            float tx=sx(x,z),ty=sy(x,y,z);
            float inset=Math.min(13,Math.min(right-left,bottom-top)*.22f);
            float minX=left+inset,maxX=right-inset,minY=top+inset,maxY=bottom-inset;
            boolean local=Math.abs(x)<=RANGE && Math.abs(z)<=RANGE && Math.abs(y)<=HALF_HEIGHT
                    && tx>=minX && tx<=maxX && ty>=minY && ty<=maxY;
            if(local){
                goalX=tx;goalY=ty;
                // Connect the POI to the pilot's horizontal plane, not to an invented surface.
                float base=sy(x,(float)pilot.y,z);
                line(tx,base,tx,ty,.85f,mark.expedition()?0x98b54280:0x985e3f85);
                if(Math.abs(ty-base)>10)line(tx-2,base,tx+2,base,1,0x9b000000|(color&0xffffff));
                boolean overlap=Math.hypot(tx-px,ty-py)<13;
                float r=overlap?9:5;
                for(int sign=-1;sign<=1;sign+=2){
                    for(int side=-1;side<=1;side+=2){
                        float cornerX=tx+sign*r,cornerY=ty+side*r;
                        outline(cornerX,cornerY,cornerX-sign*3,cornerY,color);
                        outline(cornerX,cornerY,cornerX,cornerY-side*3,color);
                    }
                }
                if(!overlap) {
                    if(!mark.expedition()&&mark.objective()==5){
                        outline(tx-2,ty,tx-.6f,ty+1.6f,color);
                        outline(tx-.6f,ty+1.6f,tx+2,ty-1.6f,color);
                    } else if(!mark.expedition()&&mark.objective()==6){
                        outline(tx-2,ty-2,tx+2,ty+2,color);
                        outline(tx-2,ty+2,tx+2,ty-2,color);
                    } else line(tx-1,ty,tx+1,ty,2,color);
                }
                // A vertical bearing remains visible in a top-down slice too.
                if(Math.abs(delta.y)>=.75 || y>slice) {
                    float sign=delta.y>0?-1:1;
                    float a=ty+sign*(r+3);
                    outline(tx-2,a-sign*2,tx,a,color);
                    outline(tx+2,a-sign*2,tx,a,color);
                }
                return;
            }

            var ray=edgeRay(delta,px,py,inset);
            goalX=ray.x;goalY=ray.y;
            arrow(ray,2,color);
        }

        private Ray edgeRay(Vec3d delta,float px,float py,float inset){
            return bearing(delta,px,py,sinYaw,cosYaw,sinPitch,cosPitch,
                    left+inset,right-inset,top+inset,bottom-inset);
        }

        private void arrow(Ray ray,int count,int color){
            float ux=ray.ux,uy=ray.uy;
            for(int i=0;i<count;i++){
                float a=ray.x-ux*i*4,b=ray.y-uy*i*4;
                outline(a-ux*4+uy*3,b-uy*4-ux*3,a,b,color);
                outline(a-ux*4-uy*3,b-uy*4+ux*3,a,b,color);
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

    record Ray(float x,float y,float ux,float uy) {}

    /** Project the relative vector, preserving altitude when top view collapses the bearing. */
    static Ray bearing(Vec3d delta,float px,float py,float sinYaw,float cosYaw,float sinPitch,float cosPitch,
                       float minX,float maxX,float minY,float maxY) {
        double dx=cosYaw*delta.x-sinYaw*delta.z;
        double along=sinYaw*delta.x+cosYaw*delta.z;
        double dy=sinPitch*along-cosPitch*delta.y;
        double length=Math.hypot(dx,dy);
        if(length<Math.max(.001,delta.length()*1e-6) || (Math.abs(delta.y)>1 && Math.hypot(delta.x,delta.z)<.75)){
            dx=0;
            dy=Math.abs(delta.y)>=.5?-Math.signum(delta.y):Math.copySign(1,along);
            length=1;
        }
        float ux=(float)(dx/length),uy=(float)(dy/length);
        // At high zoom the survey origin may lag the pilot by several blocks.
        px=MathHelper.clamp(px,minX,maxX);py=MathHelper.clamp(py,minY,maxY);
        float travel=Math.min(edgeDistance(px,ux,minX,maxX),edgeDistance(py,uy,minY,maxY));
        return new Ray(px+travel*ux,py+travel*uy,ux,uy);
    }
    private static float edgeDistance(float coordinate,float direction,float min,float max){
        if(Math.abs(direction)<1e-6f)return Float.POSITIVE_INFINITY;
        return ((direction>0?max:min)-coordinate)/direction;
    }
}
