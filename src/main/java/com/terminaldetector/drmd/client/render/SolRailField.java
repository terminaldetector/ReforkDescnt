package com.terminaldetector.drmd.client.render;

import net.minecraft.client.render.BufferBuilder;

/** Local light ribbons in the same 60 degree lens and batch as the Sol deck.
 * No particles, world lights or random state. A paused tick draws the same field. */
final class SolRailField {
    private static final float TAU = (float)(Math.PI * 2);
    private static final int CYAN=0x52e3ff, VIOLET=0xa56bff, WHITE=0xeafcff;
    private final BufferBuilder buffer;
    private final float offset;

    private SolRailField(BufferBuilder buffer, float lift) {
        this.buffer=buffer;
        this.offset=lift-300;
    }

    private static float wave(float cycles) {
        return (float)Math.sin(TAU*cycles);
    }

    static int winding(float t, int i, float charge) {
        float p=.5f+.5f*wave(t/24 + i*.119f);
        float intensity=p*p;
        return (int)(72+73*(1-p)+charge*42)<<16 |
                (int)(68+159*intensity+charge*26)<<8 | (int)(174+81*p);
    }

    static void draw(BufferBuilder buffer, float lift, float gap, float t, float charge, float surge) {
        var field = new SolRailField(buffer, lift);
        float beat = .5f+.5f*wave(t/30);
        float amplitude = 5 + beat*9 + charge*15 + surge*12;
        // The base discharge runs from shoe to shoe. A broader crest travels
        // behind it. Both have zero displacement at the contacts.
        field.arc(t, gap, amplitude, 1, CYAN, .58f+.26f*beat+.16f*charge);
        field.arc(t, gap, amplitude*.68f, -1, VIOLET, .3f+.4f*charge+.23f*(1-beat));
        for (int side=-1;side<=1;side+=2) {
            float x=gap*side;
            field.star(x,69,7+5*charge,side<0?VIOLET:CYAN,.75f);
            for(int i=0;i<4;i++) {
                float u=(t/15+i*.27f+side*.07f+1)%1;
                float dx=side*(i%2==0 ? -16 : 12)*(1+charge), dy=10+i*5+charge*15;
                float sx=x+u*dx, sy=69+u*(dy-u*10);
                field.line(sx,sy,sx+dx*.13f,sy+(dy-u*20)*.13f,.85f,
                        i%2==0?WHITE:CYAN, (1-u)*(.28f+.72f*charge));
            }
        }
        if(charge>0) {
            float center=69+amplitude;
            // Two wavefronts expand out of the beam in opposite phases.
            for(int i=0;i<2;i++) {
                float u=(t/20+.5f*i)%1;
                float r=5+u*(24+14*surge);
                float x=r,y=center;
                for(int j=1;j<=24;j++) {
                    float a=j/24f;
                    float nextX=r*wave(a+.25f), nextY=center+r*.55f*wave(a);
                    field.line(x,y,nextX,nextY,1.15f,i==0?CYAN:VIOLET,charge*(1-u));
                    x=nextX;y=nextY;
                }
            }
            field.star(0,center,10+8*charge+10*surge,CYAN,.88f*charge);
        }
    }

    private void arc(float t, float gap, float h, int side, int color, float strength) {
        float x=-gap, y=69;
        for(int i=1; i<=18; i++) {
            float u=i/18f, envelope=4*u*(1-u);
            float bend=4*wave(2*u-t/12)+2*wave(7*u+t/8)+1.5f*wave(11*u-t/6);
            float nextX=gap*(2*u-1);
            float nextY=69+envelope*(side*h + bend * (2*u-1));
            float width=1+.6f*wave(u-t/12);
            line(x,y,nextX,nextY,6+width,color,.17f*strength);
            line(x,y,nextX,nextY,2+width,color,.62f*strength);
            line(x,y,nextX,nextY,.65f+.55f*width,WHITE,strength);
            x=nextX; y=nextY;
        }
    }

    private void star(float x, float y, float radius, int color, float strength) {
        line(x-radius,y,x+radius,y,radius*.37f,color,strength*.26f);
        line(x-radius,y,x+radius,y,1.25f,WHITE,strength);
        line(x,y-radius*.68f,x,y+radius*.68f,1.4f,color,strength);
    }

    private void line(float x,float y,float toX,float toY,float width,int rgb,float opacity) {
        float dx=toX-x,dy=toY-y;
        float length2=dx*dx+dy*dy;
        if(length2<.0001f || opacity<.005f)return;
        float scale=width/(float)Math.sqrt(length2);
        float nx=-dy*scale,ny=dx*scale;
        int color=rgb | Math.min(255,(int)(255*opacity))<<24;
        float z=-519.61524f-332;
        buffer.vertex(x-nx,offset+y-ny,z).color(color);
        buffer.vertex(x+nx,offset+y+ny,z).color(color);
        buffer.vertex(toX+nx,offset+toY+ny,z).color(color);
        buffer.vertex(toX-nx,offset+toY-ny,z).color(color);
    }
}
