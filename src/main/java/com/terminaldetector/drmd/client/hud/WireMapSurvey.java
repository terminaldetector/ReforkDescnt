package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Owned by the inventory screen. One horizontal slice per UI tick, with no chunk tickets. */
public final class WireMapSurvey {
    public record Segment(float x1,float y1,float z1,float x2,float y2,float z2,int kind) {}
    static final int R=24, H=12, WIDTH=R*2, LEVELS=H*2;
    private static final int AREA=WIDTH*WIDTH, LIMIT=1800, BODY_LIMIT=16, BANDS=9;
    private static final byte UNKNOWN=-1;
    private final byte[][] samples=new byte[LEVELS][AREA];
    private final byte[][] upright=new byte[LEVELS][AREA];
    private final Lines[] layers=new Lines[LEVELS];
    private final Lines vertical=new Lines(144);
    private final Vec3d[] corners=new Vec3d[8];
    private final ArrayList<Segment> bodies=new ArrayList<>(BODY_LIMIT*12);
    private byte[] next=new byte[AREA];
    private ClientWorld world;
    private Vec3d origin=Vec3d.ZERO;
    private int x0,y0,z0,cursor,scanned;
    private List<Segment> terrain=List.of(), rotating=List.of(), edges=List.of();

    public WireMapSurvey() {
        for(int i=0;i<LEVELS;i++) layers[i]=new Lines(72);
    }
    public Vec3d origin(){return origin;}
    public List<Segment> edges(){return edges;}
    public int progress(){return scanned*100/LEVELS;}

    public void tick(MinecraftClient mc) {
        tick(mc,mc.player==null?null:mc.player.getBlockPos());
    }

    /** Bridge sensors use the hull's mass centre instead of the player's cabin position. */
    public void tick(MinecraftClient mc,BlockPos p) {
        if(mc.world==null||mc.player==null||p==null){
            world=null;
            edges=terrain=rotating=List.of();
            scanned=0;
            return;
        }
        if(world!=mc.world||Math.abs(p.getX()-x0)>5||Math.abs(p.getZ()-z0)>5||Math.abs(p.getY()-y0)>3){
            reset(p);
            world=mc.world;
        }
        // -1, 0, -2, +1, -3, +2, ... so nearby floors and ceilings appear first.
        int level=cursor%2==0?H-1-cursor/2:H+cursor/2;
        read(level);
        boolean changed=accept(level,next);
        cursor=(cursor+1)%LEVELS;
        scanned=Math.min(scanned+1,LEVELS);
        bodies.clear();
        for(var body:BodySpatialIndex.query(world,new Box(x0-R,y0-H,z0-R,x0+R,y0+H,z0+R))){
            if(bodies.size()>=BODY_LIMIT*12)break;
            var bounds=body.collider().bounds().orElse(null);
            if(bounds==null)continue;
            for(int i=0;i<8;i++){
                var local=new Vec3d(((i&1)==0?bounds.min():bounds.max()).x(),
                        ((i&2)==0?bounds.min():bounds.max()).y(),((i&4)==0?bounds.min():bounds.max()).z());
                corners[i]=body.localToWorld(local).subtract(origin);
            }
            for(int i=0;i<8;i++)for(int bit=1;bit<=4;bit*=2)if((i&bit)==0){
                var a=corners[i];var b=corners[i|bit];
                bodies.add(new Segment((float)a.x,(float)a.y,(float)a.z,(float)b.x,(float)b.y,(float)b.z,4));
            }
        }
        if(!bodies.equals(rotating)){
            rotating=List.copyOf(bodies);
            changed=true;
        }
        if(changed){
            if(rotating.isEmpty())edges=terrain;
            else{
                var result=new ArrayList<>(terrain);
                result.addAll(rotating);
                edges=List.copyOf(result);
            }
        }
    }

    void reset(BlockPos p){
        x0=p.getX();y0=p.getY();z0=p.getZ();
        origin=Vec3d.of(p);
        for(int i=0;i<LEVELS;i++){
            Arrays.fill(samples[i],UNKNOWN);
            Arrays.fill(upright[i],(byte)0);
            layers[i].clear();
        }
        cursor=scanned=0;
        edges=terrain=rotating=List.of();
    }

    // Same native FULL ownership as LocalTerrainSections. Never retain a section between ticks.
    private void read(int level){
        int y=y0+level-H;
        Arrays.fill(next,UNKNOWN);
        if(y<world.getBottomY()||y>=world.getTopY())return;
        int sectionIndex=world.getSectionIndex(y);
        for(int cz=(z0-R)>>4;cz<=((z0+R-1)>>4);cz++)for(int cx=(x0-R)>>4;cx<=((x0+R-1)>>4);cx++){
            var chunk=CubicAvailability.fullColumnAt(world,new D6ChunkPos(cx,y>>4,cz));
            if(chunk==null)continue;
            var section=chunk.getSection(sectionIndex);
            if(section==null)continue;
            int firstX=Math.max(x0-R,cx<<4),endX=Math.min(x0+R,(cx+1)<<4);
            int firstZ=Math.max(z0-R,cz<<4),endZ=Math.min(z0+R,(cz+1)<<4);
            boolean empty=section.isEmpty();
            for(int z=firstZ;z<endZ;z++){
                int at=(z-z0+R)*WIDTH+firstX-x0+R;
                if(empty)Arrays.fill(next,at,at+endX-firstX,(byte)0);
                else for(int x=firstX;x<endX;x++)next[at++]=kind(section.getBlockState(x&15,y&15,z&15));
            }
        }
    }

    private static byte kind(BlockState s){
        if(s.isAir())return 0;
        if(!s.blocksMovement())return (byte)(s.getFluidState().isEmpty()?0:2);
        if(s.hasBlockEntity()||s.emitsRedstonePower()||s.isOf(Blocks.IRON_BLOCK)||s.isOf(Blocks.SEA_LANTERN)
                ||s.isOf(Blocks.COPPER_BLOCK)||s.isOf(Blocks.OXIDIZED_COPPER)||s.isOf(Blocks.REDSTONE_LAMP)
                ||s.isOf(Blocks.PRISMARINE_BRICKS)||s.isOf(Blocks.LODESTONE))return 3;
        return 1;
    }

    // Four samples around a lattice edge in row-major order. Never invent a wall beside missing data.
    static int edge(int a,int b,int c,int d,int u,int v){
        if((a|b|c|d)<0)return 0;
        int mask=(a>0?1:0)|(b>0?2:0)|(c>0?4:0)|(d>0?8:0);
        if(mask==0||mask==15)return 0;
        if((mask==3||mask==12)&&((u&3)!=0)&&(mask==3?a==b:c==d))return 0;
        if((mask==5||mask==10)&&((v&3)!=0)&&(mask==5?a==c:b==d))return 0;
        return Math.max(Math.max(a,b),Math.max(c,d));
    }

    boolean accept(int level,byte[] slice){
        byte[] old=samples[level];
        if(Arrays.equals(old,slice))return false;
        samples[level]=slice;
        next=old;
        byte[] column=upright[level];
        for(int z=1;z<WIDTH;z++)for(int x=1;x<WIDTH;x++){
            int i=z*WIDTH+x;
            column[i]=(byte)edge(slice[i-WIDTH-1],slice[i-WIDTH],slice[i-1],slice[i],x+x0-R,z+z0-R);
        }
        if(level>0)horizontal(level);
        if(level<LEVELS-1)horizontal(level+1);
        vertical.clear();
        for(int z=1;z<WIDTH;z++)for(int x=1;x<WIDTH;x++){
            int i=z*WIDTH+x;
            int from=0,last=0;
            for(int y=0;y<=LEVELS;y++){
                int k=y==LEVELS?0:upright[y][i];
                if(k==last)continue;
                if(last!=0)vertical.add(x-R,from-H,z-R,x-R,y-H,z-R,last);
                last=k;from=y;
            }
        }
        var result=new ArrayList<Segment>(LIMIT);
        for(int band=0;band<BANDS&&result.size()<LIMIT;band++){
            vertical.append(result,band);
            for(int i=0;i<LEVELS&&result.size()<LIMIT;i++)
                layers[i%2==0?H+i/2:H-1-i/2].append(result,band);
        }
        terrain=List.copyOf(result);
        return true;
    }

    private void horizontal(int level){
        var lines=layers[level];
        lines.clear();
        var lo=samples[level-1];var hi=samples[level];
        for(int axis=0;axis<2;axis++)for(int cross=1;cross<WIDTH;cross++){
            int stride=axis==0?WIDTH:1,step=axis==0?1:WIDTH;
            int u=(axis==0?z0:x0)+cross-R;
            int from=0,last=0;
            for(int t=0;t<=WIDTH;t++){
                int i=cross*stride+t*step;
                int k=t==WIDTH?0:edge(lo[i-stride],lo[i],hi[i-stride],hi[i],u,y0+level-H);
                if(last==k)continue;
                if(last!=0){
                    if(axis==0)lines.add(from-R,level-H,cross-R,t-R,level-H,cross-R,last);
                    else lines.add(cross-R,level-H,from-R,cross-R,level-H,t-R,last);
                }
                last=k;from=t;
            }
        }
    }

    List<Segment> terrain(){return terrain;}

    /** Cap each distance band separately so nearby passages survive a dense outer skyline. */
    private static final class Lines {
        private final ArrayList<ArrayList<Segment>> bands=new ArrayList<>(BANDS);
        private final int cap;
        Lines(int cap){
            this.cap=cap;
            for(int i=0;i<BANDS;i++)bands.add(new ArrayList<>());
        }
        void clear(){for(var band:bands)band.clear();}
        void add(int x,int y,int z,int x2,int y2,int z2,int kind){
            int d=Math.max(Math.max(distance(x,x2),distance(z,z2)),distance(y,y2)*2);
            var band=bands.get(d/3);
            if(band.size()<cap)band.add(new Segment(x,y,z,x2,y2,z2,kind));
        }
        static int distance(int a,int b){return Math.max(0,Math.max(a,-b));}
        void append(ArrayList<Segment> result,int band){
            for(var line:bands.get(band)){
                if(result.size()>=LIMIT)return;
                result.add(line);
            }
        }
    }
}
