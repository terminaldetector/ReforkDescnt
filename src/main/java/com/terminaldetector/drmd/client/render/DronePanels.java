package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Slot;
import com.terminaldetector.drmd.entity.model.DroneAirframe;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.MathHelper;

import static com.terminaldetector.drmd.entity.model.DroneModuleRig.*;

/** One native material pass, also used for the five physical pieces after death. */
public final class DronePanels {
    public static final Identifier SKIN=Identifier.of("drmd","textures/entity/flight_panels.png");
    private DronePanels(){}
    public static int draw(int index,AiRole role,int damage,int clamps,boolean detail,boolean powered,boolean chipped,
                           float clock,float pulse,float thrust,MatrixStack.Entry pose,VertexConsumer vertices,
                           int light,int overlay,int tint){
        return draw(index,role,null,damage,clamps,detail,powered,chipped,clock,pulse,thrust,pose,vertices,light,overlay,tint);
    }
    public static int draw(int index,AiRole role,Slot escort,int damage,int clamps,boolean detail,boolean powered,boolean chipped,
                           float clock,float pulse,float thrust,MatrixStack.Entry pose,VertexConsumer vertices,
                           int light,int overlay,int tint){
        var surfaces=DroneAirframe.forRole(role,escort).surfaces(index,detail,damage);
        boolean scar=chipped||wear(damage,index)>0;
        float sweep=powered&&index==OPTICS?.48f*MathHelper.sin(clock*.083f):0;
        float sin=sweep==0?0:MathHelper.sin(sweep),cos=sweep==0?1:MathHelper.cos(sweep);
        float side=index==PORT?-1:1;
        // Signature uses the one existing material pass. No particle, entity or
        // extra draw call per engine. Each circuit dims with its own wear counter.
        float condition=escort==null?1:1-wear(damage,index)/(float)HEALTH;
        float beacon=escort==null||!powered?0:.64f+.20f*MathHelper.sin(clock*(.062f+.015f*escort.ordinal())+side*.74f);
        int emitted=0;
        for(int f=0;f<surfaces.size();f++){
            var surface=surfaces.get(f);
            int required=switch(surface.action()){
                case STRIP_A->1;case STRIP_B->2;case STRIP_C->3;default->0;
            };
            if(required>clamps)continue;
            emitted++;
            var face=surface.face();
            var panel=face.panel();
            int rgb=face.rgb();
            int lit=light;
            if(face.emissive()){
                if(powered){
                    float intensity=index==DRIVE?.28f+.72f*thrust:index==OPTICS?.9f:.36f+.64f*pulse;
                    if(escort!=null){
                        if(surface.action()==DroneAirframe.Action.EXHAUST)intensity=.30f+.70f*thrust;
                        if(surface.action()==DroneAirframe.Action.BEACON)intensity=beacon;
                        intensity*=.24f+.76f*condition;
                        if(condition<.5f)rgb=ColorHelper.Argb.lerp(condition*2,0xfd5426,rgb);
                    }
                    rgb=ColorHelper.Argb.lerp(intensity,0x23292f,rgb);
                    lit=LightmapTextureManager.MAX_LIGHT_COORDINATE;
                }else rgb=0x282825;
            }
            float dx=0,dz=0;
            boolean swivel=false;
            switch(surface.action()){
                case LENS -> swivel=sweep!=0;

                case TOOL -> {
                    if(role==AiRole.SUPPORT||role==AiRole.GRAV){
                        dx=-.019f*side*pulse;
                        dz=.019f*pulse;
                    }else dz=-.038f*pulse;
                }
                default -> {}
            }
            int argb=(tint&0xff000000)
                |(((tint>>16&255)*(rgb>>16&255)/255)<<16)
                |(((tint>>8&255)*(rgb>>8&255)/255)<<8)
                |(tint&255)*(rgb&255)/255;
            var n=face.normal();
            float nx=swivel?n.x()*cos-n.y()*sin:n.x(),ny=swivel?n.y()*cos+n.x()*sin:n.y();
            for(int j=0;j<4;j++){
                var p=face.vertices().get(j);
                float x=swivel?p.x()*cos-p.y()*sin:p.x(),y=swivel?p.y()*cos+p.x()*sin:p.y();
                if(surface.action()==DroneAirframe.Action.DOOR)y*=1-.93f*pulse;
                vertices.vertex(pose,x+dx,y,p.z()+dz).color(argb).texture(panel.u(j,scar),panel.v(j))
                    .overlay(overlay).light(lit).normal(pose,nx,ny,n.z());
            }
        }
        return emitted;
    }
}
