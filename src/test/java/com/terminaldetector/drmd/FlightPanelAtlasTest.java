package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh.Panel;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Original trim sheet source. Run main from the repository root to regenerate the PNG. */
class FlightPanelAtlasTest {
    private static final String ASSET="assets/drmd/textures/entity/flight_panels.png";

    private static void box(Graphics2D g,int shade,int x,int y,int w,int h) {
        g.setColor(new Color(shade,shade,shade));
        g.fillRect(x,y,w,h);
    }
    private static void rim(Graphics2D g,int shade,int inset) {
        box(g,shade,inset,inset,32-2*inset,32-2*inset);
    }
    private static void bevel(Graphics2D g,int inset,int shade) {
        int n=32-2*inset;
        box(g,40,inset,inset,n,n);
        box(g,shade,inset+1,inset+1,n-2,n-2);
        box(g,Math.min(shade+44,255),inset+1,inset+1,n-2,1);
        box(g,Math.max(30,shade-60),inset+1,inset+n-2,n-2,1);
    }
    private static void draw(Graphics2D g,Panel panel,boolean chipped) {
        bevel(g,0,168);
        switch(panel){
            case BARE -> rim(g,255,0);
            case SHELL,BROW,SPINE -> {
                bevel(g,2,215);
                box(g,68,6,2,20,3);
                box(g,92,4,22,24,4);
                for(int x=6;x<27;x+=4) box(g,201,x,23,2,2);
                if(panel==Panel.SHELL){
                    box(g,110,13,9,6,7);
                    box(g,255,14,10,4,5);
                } else if(panel==Panel.SPINE){
                    box(g,86,10,0,12,32);
                    box(g,26,12,0,8,32);
                    for(int y=1;y<32;y+=4) box(g,174,13,y,6,2);
                } else {
                    box(g,74,2,4,5,13);
                    box(g,74,25,4,5,13);
                    box(g,255,12,3,8,1);
                }
            }
            case RIM,LOUVRE,TRAILING,LOWER -> {
                bevel(g,3,panel==Panel.LOUVRE?108:164);
                box(g,48,6,4,20,24);
                for(int y=5;y<27;y+=4){
                    box(g,178,7,y,18,1);
                    box(g,99,7,y+1,18,1);
                }
                if(panel==Panel.RIM) bevel(g,8,90);
                if(panel==Panel.TRAILING) box(g,238,3,20,26,6);
                if(panel==Panel.LOWER) box(g,138,20,0,7,32);
            }
            case MANEUVER -> {
                bevel(g,2,123);
                for(int r=12;r>1;r-=3){
                    int q=r==12?185:r==9?45:r==6?105:21;
                    g.setColor(new Color(q,q,q));
                    g.fillOval(16-r,16-r,2*r,2*r);
                }
                box(g,240,15,15,2,2);
            }
            case LEFT,RIGHT -> {
                if(panel==Panel.RIGHT){g.translate(32,0);g.scale(-1,1);}
                bevel(g,1,206);
                box(g,67,0,0,6,32);
                box(g,255,3,5,2,21);
                box(g,76,8,0,1,32);
                box(g,108,22,0,9,32);
                box(g,30,24,4,7,24);
                for(int y=5;y<28;y+=3)box(g,163,25,y,6,1);
                for(int x=12;x<19;x++)box(g,87,x,x+4,1,5);
                box(g,255,13,8,3,1);
            }
            case NECK,JUNCTION -> {
                rim(g,49,0);
                for(int x=0;x<32;x+=8){
                    box(g,114,x,0,5,32);
                    box(g,204,x+1,0,2,32);
                }
                box(g,85,0,3,32,5);
                box(g,201,0,4,32,2);
                box(g,133,0,22,32,4);
            }
            case EYE -> {
                g.setBackground(new Color(0,true));g.clearRect(0,0,32,32);
                for(int r=16;r>0;r-=3){
                    int q=r==16?54:r==13?206:r==10?27:r==7?108:252;
                    g.setColor(new Color(q,q,q));
                    g.fillOval(16-r,16-r,2*r,2*r);
                }
                box(g,240,15,1,2,7);
                box(g,253,12,11,2,2);
                return;
            }
            case OPTIC -> {
                rim(g,42,0);rim(g,228,2);rim(g,102,5);rim(g,33,8);
                rim(g,242,11);rim(g,182,14);
                box(g,45,0,15,9,2);box(g,45,23,15,9,2);
                return;
            }
            case DRIVE -> {
                rim(g,26,0);
                for(int x:new int[]{2,18}){
                    box(g,98,x,4,12,24);
                    box(g,42,x+1,5,10,22);
                    box(g,247,x+2,7,8,18);
                    for(int y=10;y<25;y+=4)box(g,148,x+2,y,8,1);
                }
                return;
            }
        }
        for(int x:new int[]{2,28})for(int y:new int[]{2,28}) {
            box(g,54,x,y,2,2);box(g,210,x,y,1,1);
        }
        if(chipped){
            for(int i=0;i<17;i++){
                int x=5+i,y=8+i/2+(i*3%4);
                box(g,249,x,y-1,2,4);
                box(g,32,x,y,3,2);
            }
            box(g,34,13,10,7,10);box(g,98,14,12,5,3);
            box(g,229,14,16,2,3);
        }
    }
    private static BufferedImage atlas(){
        var pixels=new BufferedImage(256,128,BufferedImage.TYPE_INT_ARGB);
        Graphics2D root=pixels.createGraphics();
        for(Panel p:Panel.values())for(int bank=0;bank<2;bank++) {
            var tile=(Graphics2D)root.create(bank*128+p.ordinal()%4*32,p.ordinal()/4*32,32,32);
            draw(tile,p,bank==1);
            tile.dispose();
        }
        root.dispose();
        return pixels;
    }
    public static void main(String[] args) throws IOException {
        ImageIO.write(atlas(),"png",Path.of("src/main/resources",ASSET).toFile());
    }

    @Test void bothDamageBanksArePackagedAndMapped() throws IOException {
        try(var stream=getClass().getClassLoader().getResourceAsStream(ASSET)){
            assertNotNull(stream);
            var image=ImageIO.read(stream);
            assertEquals(256,image.getWidth());assertEquals(128,image.getHeight());
            for(var k:new FlightEnemyKind[]{FlightEnemyKind.ORB,FlightEnemyKind.JET}){
                for(var face:FlightEnemyMesh.faces(k)){
                    var panel=face.panel();
                    assertNotEquals(Panel.BARE,panel);
                    for(int i=0;i<4;i++){
                        assertTrue(panel.u(i,false)>0&&panel.u(i,true)<1&&panel.v(i)>0&&panel.v(i)<1);
                        assertEquals(.5f,panel.u(i,true)-panel.u(i,false));
                    }
                }
            }
            assertNotEquals(image.getRGB(15+32,15),image.getRGB(15+32+128,15));
        }
    }

    @Test void flexStopsKeepBothWingsInsideTheirRespectiveBodies(){
        var jet=FlightEnemyKind.JET;
        var rig=com.terminaldetector.drmd.entity.model.FlightWreckRig.create(jet,1);
        assertEquals(0,FlightEnemyMesh.jetFlex(Float.NaN));
        for(int bank=-180;bank<=180;bank+=5){
            double angle=FlightEnemyMesh.jetFlex(bank);
            assertTrue(Math.abs(angle)<=Math.toRadians(4)+1e-6);
            for(int i=0;i<8;i++){
                var part=rig.segments().get(i<4?1:2);
                var centre=part.restPosition();var half=part.halfExtents();
                double pivot=Math.copySign(FlightEnemyMesh.JET_HINGE,centre.x());
                for(var p:FlightEnemyMesh.faces(jet).get(i).vertices()){
                    double x=pivot+(p.x()-pivot)*Math.cos(angle)-p.y()*Math.sin(angle);
                    double y=(p.x()-pivot)*Math.sin(angle)+p.y()*Math.cos(angle);
                    assertTrue(Math.abs(x-centre.x())<=half.x()&&Math.abs(y-centre.y())<=half.y());
                    assertTrue(x*x+y*y+p.z()*p.z()<=jet.diameter*jet.diameter/4);
                }
            }
        }
    }
}
