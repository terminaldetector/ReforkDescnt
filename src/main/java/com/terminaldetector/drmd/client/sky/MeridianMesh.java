package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.TechCity;
import java.util.Arrays;
import static com.terminaldetector.drmd.world.level.TechCity.Cell.AIR;

/** Surface proxy in block coordinates relative to the street centre. Only the
 * street is sampled as a raster. The skyline costs one envelope per parcel. */
final class MeridianMesh {
    private static final int IRON=0xffadb8c5, BLACK=0xff303241, COPPER=0xffb36b4e,
            TEAL=0xff357979, GLASS=0xff285764, ROAD=0xff484756, DECK=0xff989caa,
            YELLOW=0xffedab34, WARM_LIGHT=0x01ffba5b, COOL_LIGHT=0x019afff6, PURPLE=0x01deafff;
    // Vertex XYZ fits a single integer. One extra word per quad selects the material.
    private int[] faces=new int[32768];
    private int size;
    final MeridianCoverage sections=new MeridianCoverage();
    private MeridianMesh() {}

    static MeridianMesh build() {
        var mesh=new MeridianMesh();
        mesh.street();
        mesh.pyramid();
        for(int x=-112;x<=112;x+=32) for(int z=-112;z<=112;z+=32)
            if(Math.max(Math.abs(x),Math.abs(z))>=64) mesh.tower(x,z);
        return mesh;
    }

    int quads(){return size/5;}

    void emit(CubismStationMesh.Sink sink) {
        for(int i=0;i<size;i+=5) for(int j=1;j<=4;j++){
            int p=faces[i+j];
            sink.vertex((p&511)-160, (p>>>18)-64, ((p>>>9)&511)-160, faces[i]);
        }
    }

    private static TechCity.Cell cell(int x,int y,int z) {
        return TechCity.cell(TechCity.CENTER_X+x, TechCity.DECK_Y+y, TechCity.CENTER_Z+z);
    }

    private static int lamp(TechCity.Cell c) {
        return switch(c){
            case WARM -> WARM_LIGHT;
            case COOL -> COOL_LIGHT;
            case VIOLET -> PURPLE;
            default -> throw new IllegalStateException("Unknown Meridian beacon "+c);
        };
    }

    private void street() {
        int edge=136, n=edge*2+1;
        int[] tiles=new int[n*n];
        for(int z=0;z<n;z++) for(int x=0;x<n;x++)
            tiles[z*n+x]=switch(cell(x-edge,0,z-edge)){
                case AIR -> 0;
                case WARM -> WARM_LIGHT;
                case COOL -> COOL_LIGHT;
                case TEAL -> TEAL;
                case STRIPE -> YELLOW;
                case ROAD -> ROAD;
                default -> DECK;
            };
        for(int z=0;z<n;z++) for(int x=0;x<n;x++){
            int c=tiles[z*n+x];
            if(c==0)continue;
            int end=x+1, south=z+1;
            while(end<n && tiles[z*n+end]==c)end++;
            rows:while(south<n){
                for(int u=x;u<end;u++)if(tiles[south*n+u]!=c)break rows;
                south++;
            }
            for(int v=z;v<south;v++)Arrays.fill(tiles,v*n+x,v*n+end,0);
            top(x-edge,z-edge,end-edge,south-edge,1,c);
        }
        for(int r=edge;r<=TechCity.RADIUS;r++){
            int y=1-(r-edge)*4;
            sides(0,0,r,y-4,y,BLACK);
            if(r>edge)rim(0,0,r,1,y,COPPER);
        }
        for(int s=-16;s<=16;s+=32)for(int dir:new int[]{-1,1}){
            int a=dir>0?48:-128, b=dir>0?129:-47;
            box(s-3,a,s+4,b,23,25,TEAL,IRON);
            box(a,s-3,b,s+4,23,25,TEAL,IRON);
        }
    }

    private void pyramid(){
        for(int h=1,r=55;h<97;h+=8,r-=4){
            sides(0,0,r,h,h+2,COPPER);
            sides(0,0,r,h+2,h+5,GLASS);
            sides(0,0,r,h+5,h+6,BLACK);
            sides(0,0,r,h+6,h+7,COOL_LIGHT);
            sides(0,0,r,h+7,h+8,TEAL);
            rim(0,0,r,4,h+8,COPPER);
        }
        box(-9,-9,10,10,97,98,COOL_LIGHT,IRON);
        box(0,0,1,1,98,TechCity.HEIGHT,COPPER,COPPER);
        box(0,0,1,1,TechCity.HEIGHT,TechCity.HEIGHT+1,WARM_LIGHT,WARM_LIGHT);
        for(int s=-6;s<=6;s+=12){
            box(0,s,1,s+1,98,126,IRON,PURPLE);
            box(s,0,s+1,1,98,126,IRON,PURPLE);
        }
        for(int y=112;y<=124;y+=12){
            box(-5,0,6,1,y,y+1,COOL_LIGHT,COOL_LIGHT);
            box(0,-5,1,6,y,y+1,COOL_LIGHT,COOL_LIGHT);
        }
    }

    private void tower(int x,int z){
        // Read the real roof, bevel light and glazing. Includes the two low,
        // mastless workshop roofs without duplicating the generator's seed.
        int roof=TechCity.HEIGHT&~7;
        while(roof>0 && cell(x+3,roof,z+4)==AIR)roof-=8;
        if(roof==0)return;
        int beacon=lamp(cell(x+8,6,z+11));
        // Alpha tags 2 and 3 select the two glazed facades in the fragment shader.
        int facade=(beacon&0xffffff)|(cell(x+1,2,z+11)==TechCity.Cell.GLASS ? 0x02000000 : 0x03000000);
        int y=roof+1;
        sides(x,z,11,1,y,facade,3);
        // Coplanar caps share the exact bevel edges. Keep the workshop's
        // yellow outline and the ordinary skylight out of the deck triangles.
        quad(DECK,pos(x-8,y,z-11),pos(x-11,y,z-8),pos(x+12,y,z-8),pos(x+9,y,z-11));
        quad(DECK,pos(x-11,y,z+9),pos(x-8,y,z+12),pos(x+9,y,z+12),pos(x+12,y,z+9));
        sections.include(x-11,y-1,z-11,x+11,y-1,z+11);
        if(cell(x+6,roof+3,z)!=TechCity.Cell.TEAL){
            top(x-11,z-8,x-9,z+9,y,DECK);
            top(x+10,z-8,x+12,z+9,y,DECK);
            top(x-9,z-8,x-8,z+9,y,YELLOW);
            top(x+9,z-8,x+10,z+9,y,YELLOW);
            top(x-8,z-8,x+9,z+9,y,DECK);
            box(x+5,z,x+6,z+1,y,y+2,IRON,YELLOW);
            return;
        }
        top(x-11,z-8,x-2,z+9,y,DECK);
        top(x+3,z-8,x+12,z+9,y,DECK);
        top(x-2,z-8,x+3,z-2,y,DECK);
        top(x-2,z+3,x+3,z+9,y,DECK);
        top(x-2,z-2,x+3,z+3,y,GLASS);
        sides(x,z,6,y,y+3,BLACK);
        rim(x,z,6,1,y+3,TEAL);
        for(int i=-6;i<=6;i+=12)for(int j=-6;j<=6;j+=12)
            box(x+i,z+j,x+i+1,z+j+1,y+3,y+4,beacon,beacon);
        box(x+6,z-6,x+7,z-5,y+4,y+11,COPPER,COPPER);
        box(x+6,z-6,x+7,z-5,y+11,y+12,WARM_LIGHT,WARM_LIGHT);
    }

    private void rim(int x,int z,int r,int width,int y,int c){
        top(x-r,z-r,x+r+1,z-r+width,y,c);
        top(x-r,z+r+1-width,x+r+1,z+r+1,y,c);
        top(x-r,z-r+width,x-r+width,z+r+1-width,y,c);
        top(x+r+1-width,z-r+width,x+r+1,z+r+1-width,y,c);
    }

    private void sides(int x,int z,int r,int a,int b,int c){sides(x,z,r,a,b,c,0);}

    private void sides(int x,int z,int r,int a,int b,int c,int bevel){
        int l=x-r,n=z-r,e=x+r+1,s=z+r+1;
        wall(l+bevel,s,e-bevel,s,a,b,c);
        wall(e-bevel,n,l+bevel,n,a,b,c);
        wall(l,n+bevel,l,s-bevel,a,b,c);
        wall(e,s-bevel,e,n+bevel,a,b,c);
        if(bevel!=0){
            wall(l,s-bevel,l+bevel,s,a,b,c);
            wall(e-bevel,s,e,s-bevel,a,b,c);
            wall(e,n+bevel,e-bevel,n,a,b,c);
            wall(l+bevel,n,l,n+bevel,a,b,c);
        }
    }

    private void box(int l,int n,int e,int s,int a,int b,int c,int cap){
        top(l,n,e,s,b,cap);
        wall(l,s,e,s,a,b,c);
        wall(e,n,l,n,a,b,c);
        wall(l,n,l,s,a,b,c);
        wall(e,s,e,n,a,b,c);
    }

    private void wall(int x,int z,int u,int v,int a,int b,int c){
        quad(c,pos(x,a,z),pos(u,a,v),pos(u,b,v),pos(x,b,z));
        int l=Math.min(x,u),n=Math.min(z,v);
        if(x==u && v<z)l--;
        if(z==v && u>x)n--;
        sections.include(l,a,n,Math.max(l,Math.max(x,u)-1),b-1,Math.max(n,Math.max(z,v)-1));
    }

    private void top(int l,int n,int e,int s,int y,int c){
        quad(c,pos(l,y,n),pos(l,y,s),pos(e,y,s),pos(e,y,n));
        sections.include(l,y-1,n,e-1,y-1,s-1);
    }

    private static int pos(int x,int y,int z){return (x+160)|((z+160)<<9)|((y+64)<<18);}

    private void quad(int c,int a,int b,int d,int e){
        if(size+5>faces.length)faces=Arrays.copyOf(faces,faces.length*2);
        faces[size++]=c;faces[size++]=a;faces[size++]=b;faces[size++]=d;faces[size++]=e;
    }
}
