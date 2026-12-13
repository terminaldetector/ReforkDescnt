package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.ai.ScannerContact;
import com.terminaldetector.drmd.entity.mob.ScannerEntity;
import net.minecraft.client.model.*;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector3f;

import java.util.ArrayList;

/** P3 scanner. Original rigid optics and three folding aerials, using the existing
 * 64x64 scanner atlas (steel, orange pod, white lens and blue trim islands).
 * Axes, scale, sensor damage proxy and pod spacing are defined by ScannerRig. */
public final class ScannerModel extends EntityModel<ScannerEntity> {
    private final ModelPart body, rotor, beacons, cables, gouge;
    private final ModelPart[] vanes=new ModelPart[3];
    private final Profile close=new Profile(12), far=new Profile(6);
    private boolean detail, damaged, offline, pulse;
    private int lens;

    public ScannerModel(ModelPart root) {
        body=root.getChild("shell");
        rotor=root.getChild("reticle");
        beacons=root.getChild("transmitter");
        cables=root.getChild("service");
        gouge=root.getChild("fracture");
        for(int i=0;i<3;i++)vanes[i]=body.getChild("arm"+i).getChild("aerial");
    }
    public void detail(boolean value){detail=value;}

    public static TexturedModelData getTexturedModelData() {
        ModelData data=new ModelData();
        var root=data.getRoot();
        var body=root.addChild("shell",ModelPartBuilder.create(),ModelTransform.NONE);
        var rotor=root.addChild("reticle",ModelPartBuilder.create(),ModelTransform.NONE);
        var beacons=root.addChild("transmitter",ModelPartBuilder.create(),ModelTransform.NONE);
        var cables=root.addChild("service",ModelPartBuilder.create(),ModelTransform.NONE);
        root.addChild("fracture",ModelPartBuilder.create().uv(1,35)
                .cuboid(-.24f,-2.16f,ScannerRig.GLASS_Z,.48f,3.8f,.12f)
                .uv(2,34).cuboid(.15f,.31f,ScannerRig.GLASS_Z,1.9f,.38f,.12f),
                ModelTransform.of(0,0,0,0,0,-.7f));
        for(int i=0;i<3;i++) {
            var pivot=ModelTransform.of(0,0,0,0,0,i*ScannerRig.ARM_ANGLE);
            float r=ScannerRig.POD_RADIUS;
            var arm=body.addChild("arm"+i,ModelPartBuilder.create()
                    .uv(9,0).cuboid(2.6f,-.95f,-2.7f,3,2,4)
                    .uv(0,34).cuboid(r-1.5f,-1.5f,-3.3f,3,3,6)
                    .uv(17,19).cuboid(r-1.25f,-1.25f,-4.75f,2.5f,2.5f,1.5f)
                    .uv(2,34).cuboid(r-1.1f,-1.1f,2.65f,2.2f,2.2f,1.1f),pivot);
            arm.addChild("aerial",ModelPartBuilder.create()
                    .uv(16,20).cuboid(-.45f,-1.35f,-.5f,.9f,2.7f,3.8f)
                    .uv(18,34).cuboid(-.4f,-.4f,3.3f,.8f,.8f,1.3f),
                    ModelTransform.pivot(r+1.25f,0,-3.4f));
            cables.addChild("bridge"+i,ModelPartBuilder.create()
                    .uv(18,34).cuboid(4.05f,-.3f,.7f,1,1,3)
                    .uv(9,0).cuboid(r-1.24f,1.53f,-1,2.5f,.4f,2)
                    .uv(9,0).cuboid(r-1.24f,-1.93f,-1,2.5f,.4f,2),pivot);
            rotor.addChild("index"+i,ModelPartBuilder.create().uv(34,2)
                    .cuboid(1.7f,-.25f,ScannerRig.GLASS_Z,.7f,.5f,.12f),pivot);
            beacons.addChild("relay"+i,ModelPartBuilder.create().uv(34,2)
                    .cuboid(r-.65f,-.65f,-4.88f,1.3f,1.3f,.14f)
                    .uv(34,2).cuboid(r-.54f,-.54f,3.72f,1.08f,1.08f,.1f),pivot);
        }
        return TexturedModelData.of(data,64,64);
    }

    @Override public void setAngles(ScannerEntity entity,float limb,float stride,float age,float headYaw,float headPitch){
        var phase=entity.scanPhase();
        damaged=entity.opticsHealth()<ScannerRig.EYE_HP;
        offline=phase==ScannerContact.Phase.OFF;
        pulse=phase==ScannerContact.Phase.RELAY;
        lens=switch(phase){
            case SWEEP -> 0xff4adfff;
            case SEARCH -> 0xffffb433;
            case TRACK -> 0xffff5a25;
            case RELAY -> 0xffe6ffff;
            case OFF -> 0xff272832;
        };
        float opening=entity.aperture(MathHelper.clamp(age-entity.age,0,1));
        for(var vane:vanes)vane.yaw=.05f+opening*.85f;
        rotor.roll=(float)Math.toRadians(entity.getScanSpin());
    }
    @Override public void render(MatrixStack m,VertexConsumer out,int light,int overlay,int color) {
        int alpha=color&0xff000000;
        (detail?close:far).render(m.peek(),out,light,overlay,alpha,lens,offline,damaged);
        body.render(m,out,light,overlay,color);
        if(detail)cables.render(m,out,light,overlay,color);
        if(damaged)gouge.render(m,out,light,overlay,color);
        if(!offline){
            if(detail)rotor.render(m,out,0xf000f0,overlay,alpha|0xefffff);
            beacons.render(m,out,0xf000f0,overlay,alpha|(pulse?0xfafaff:0x287090));
        }
    }

    // Concentric turned sections run from the aft fan through the ceramic
    // shoulder to the lens. Both meshes are baked once at layer creation.
    private record Panel(Vector3f a,Vector3f b,Vector3f c,Vector3f d,Vector3f normal,int paint){}
    private static final class Profile {
        final Panel[] panels;
        Profile(int sides) {
            float[] z={-7,-7,-5.7f,-5.7f,-4,1.2f,1.8f,3.6f,4.5f,4.5f,6.6f,6.6f,
                    ScannerRig.GLASS_Z,ScannerRig.GLASS_Z,ScannerRig.GLASS_Z};
            float[] r={0,2.6f,2.6f,3.4f,4.15f,4.15f,4.15f,4.15f,3.55f,3.1f,3.1f,
                    ScannerRig.GLASS_RADIUS,ScannerRig.GLASS_RADIUS,1.5f,0};
            int[] paints={1,2,3,2,4,3,5,4,2,3,4,2,1,6};
            var baked=new ArrayList<Panel>();
            for(int j=0;j<paints.length;j++)for(int i=0;i<sides;i++){
                double angle=i*Math.PI*2/sides,next=(i+1)*Math.PI*2/sides;
                var a=point(r[j],angle,z[j]);var b=point(r[j],next,z[j]);
                var c=point(r[j+1],next,z[j+1]);var d=point(r[j+1],angle,z[j+1]);
                var n=new Vector3f(c).sub(a).cross(new Vector3f(d).sub(b)).normalize();
                baked.add(new Panel(a,b,c,d,n,paints[j]));
            }
            panels=baked.toArray(Panel[]::new);
        }
        private static Vector3f point(float r,double a,float z){
            return new Vector3f((float)Math.cos(a)*r,(float)Math.sin(a)*r,z).mul(1/16f);
        }
        void render(MatrixStack.Entry entry,VertexConsumer out,int light,int overlay,int alpha,int lens,boolean offline,boolean chipped) {
            for(var p:panels) {
                int rgb=switch(p.paint) {
                    case 1 -> 0x101524;
                    case 2 -> 0x344259;
                    case 3 -> 0x8195a3;
                    case 4 -> chipped?0x755145:0xe9a358;
                    case 5 -> 0xc3ced8;
                    default -> lens&0xffffff;
                };
                int lit=p.paint==6&&!offline?0xf000f0:light;
                // White centre of the original lens island gives coloured anodised panels.
                vertex(out,entry,p.a,p.normal,alpha|rgb,lit,overlay,35,3);
                vertex(out,entry,p.b,p.normal,alpha|rgb,lit,overlay,36,3);
                vertex(out,entry,p.c,p.normal,alpha|rgb,lit,overlay,36,4);
                vertex(out,entry,p.d,p.normal,alpha|rgb,lit,overlay,35,4);
            }
        }
        private static void vertex(VertexConsumer out,MatrixStack.Entry entry,Vector3f p,Vector3f n,int argb,int light,int overlay,int u,int v){
            out.vertex(entry,p.x,p.y,p.z).color(argb).texture((u+.5f)/64,(v+.5f)/64)
                    .overlay(overlay).light(light).normal(entry,n.x,n.y,n.z);
        }
    }
}
