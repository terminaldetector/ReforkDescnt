package com.terminaldetector.drmd.client.hud;

import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class HudRasterTest {
    private static final class Screen implements HudRaster.Fill {
        int calls;
        final int[] samples = new int[96 * 96];
        public void draw(int x0,int y0,int x1,int y1,int color) {
            assertTrue(x1 > x0 && y1 > y0 && color == 42);
            calls++;
            for (int y=y0;y<y1;y++) for (int x=x0;x<x1;x++) samples[(y+48)*96+x+48]++;
        }
    }

    @Test void repeatedRingSamplesStillBlendTwice() {
        for (int r=1;r<=32;r++) {
            int steps=Math.max(16, r*6);
            Screen expected = new Screen();
            for (int i=0;i<steps;i++) {
                double angle = Math.PI * 2 * i / steps;
                int x=(int)Math.round(Math.cos(angle)*r), y=(int)Math.round(Math.sin(angle)*r);
                expected.draw(x,y,x+1,y+1,42);
            }
            for (int pass=0;pass<2;pass++) {
                Screen actual = new Screen();
                HudRaster.ring(actual,0,0,r,42);
                assertArrayEquals(expected.samples,actual.samples);
                if (r>=8) assertTrue(actual.calls < steps);
            }
        }
    }

    @Test void clippedSpansFollowBresenhamInBothDirections() {
        var random = new Random(41);
        for (int n=0;n<1000;n++) {
            int x=random.nextInt(161)-80, y=random.nextInt(161)-80;
            int tx=random.nextInt(161)-80, ty=random.nextInt(161)-80;
            Screen actual=new Screen(), expected=new Screen();
            HudRaster.segment(actual,x,y,tx,ty,42,-30,-35,60,70);
            int dx=Math.abs(x-tx),dy=Math.abs(y-ty),err=dx-dy;
            int sx=x<tx?1:-1,sy=y<ty?1:-1;
            while (true) {
                if (x>=-30 && x<30 && y>=-35 && y<35) expected.draw(x,y,x+1,y+1,42);
                if (x==tx && y==ty) break;
                int twice=2*err;
                if (twice > -dy) {err-=dy; x+=sx;}
                if (twice < dx) {err+=dx; y+=sy;}
            }
            assertArrayEquals(expected.samples,actual.samples);
        }
    }

    @Test void chartKeepsDistantSurfaceAndMarkersTogetherAtBothAltitudeLimits() {
        for (int h : new int[]{-523287,-100,-31,-30,0,29,30,80,523287}) {
            int offset=HudRaster.heightOffset(h);
            assertEquals(Math.clamp(h,-30,30),h-offset);
            assertEquals(17,(h+17-offset) - (h-offset));
        }
    }

    @Test void verticalCliffCrossesThePanelWithBothEndsOutside() {
        Screen out=new Screen();
        HudRaster.segment(out,0,-523287,0,523287,42,-30,-35,60,70);
        assertEquals(1,out.calls);
        assertEquals(70,java.util.Arrays.stream(out.samples).sum());
    }
}
