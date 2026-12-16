package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.entity.SupporterEntity;
import net.minecraft.client.model.*;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Vector3f;
import java.util.ArrayList;

/** Original utility drone. Vanilla model coordinates, nose -Z, 16 units per block.
 * The amber fairing is a single bevelled shell. The search lamps pivot independently
 * of the face and the rear chevrons remain legible when following the guide. */
public final class SupporterModel extends EntityModel<SupporterEntity> {
    private static final int FULL=0xf000f0;
    private static final int GOLD=0xfffdba29, IVORY=0xffe7e5cd, STEEL=0xff3f5261, GRAPHITE=0xff172332;
    private static final int CYAN=0xff52deff, MINT=0xff59ffb4;
    private final ModelPart chassis, markings, optics, chevrons, rails, beacons, fan;
    private final ModelPart[] arms=new ModelPart[2], lamps=new ModelPart[2];
    private final Panel[] fairing=bake();
    private float pitch,bank,hover;
    private boolean guiding,lit,upgraded,awake;

    public SupporterModel(ModelPart root) {
        chassis=root.getChild("chassis");
        markings=root.getChild("stripe");
        optics=root.getChild("optics");
        chevrons=root.getChild("guidance");
        rails=root.getChild("extension");
        beacons=root.getChild("beacons");
        fan=root.getChild("impeller");
        for(int i=0;i<2;i++){
            arms[i]=root.getChild("lightArm"+i);
            lamps[i]=root.getChild("spot"+i);
        }
    }

    public static TexturedModelData getTexturedModelData() {
        var data=new ModelData();
        var root=data.getRoot();
        root.addChild("chassis",ModelPartBuilder.create().uv(0,0)
                .cuboid(-3.1f,-1.7f,-3.9f,6.2f,3.4f,1.1f)
                .cuboid(-2.6f,-1.9f,3.55f,5.2f,3.8f,1.1f)
                .cuboid(-1.7f,-3.65f,-.5f,3.4f,.9f,1)
                .cuboid(-1.7f,-3,0, .55f,.65f,.5f)
                .cuboid(1.15f,-3,0,.55f,.65f,.5f)
                .cuboid(-2.35f,2.4f,-1.9f,4.7f,.8f,4),ModelTransform.NONE);
        root.addChild("stripe",ModelPartBuilder.create().uv(0,0)
                .cuboid(-.52f,-2.97f,-2.9f,1.04f,.25f,5.9f)
                .cuboid(-.52f,2.73f,-2.9f,1.04f,.25f,5.9f),ModelTransform.NONE);
        root.addChild("optics",ModelPartBuilder.create().uv(0,0)
                .cuboid(-1.92f,-.88f,-4.04f,.88f,1.76f,.19f)
                .cuboid(1.04f,-.88f,-4.04f,.88f,1.76f,.19f)
                .cuboid(-1.08f,-.25f,-4f,2.16f,.50f,.12f),ModelTransform.NONE);
        root.addChild("impeller",ModelPartBuilder.create().uv(0,0)
                .cuboid(-2,.02f,-.3f,4,.32f,.6f)
                .cuboid(-.3f,.02f,-2,.6f,.32f,4),ModelTransform.pivot(0,3.2f,0));
        var chevrons=root.addChild("guidance",ModelPartBuilder.create(),ModelTransform.NONE);
        var upgrade=root.addChild("extension",ModelPartBuilder.create(),ModelTransform.NONE);
        var beacons=root.addChild("beacons",ModelPartBuilder.create(),ModelTransform.NONE);
        for(int i=0;i<2;i++){
            int side=2*i-1;
            chevrons.addChild("chevron"+i,ModelPartBuilder.create().uv(0,0)
                    .cuboid(-1.14f,-.3f,0,2.28f,.6f,.16f),ModelTransform.of(side*.77f,0,4.65f,0,0,side*.73f));
            var antenna=ModelTransform.of(2.26f*side,-2.45f,2.25f,0,0,.38f*side);
            upgrade.addChild("rail"+i,ModelPartBuilder.create().uv(0,0)
                    .cuboid(-.38f,-2.18f,-.5f,.76f,2.8f,1.5f)
                    .cuboid(-.45f,-1.5f,-1.2f,.9f,.6f,2.55f),antenna);
            beacons.addChild("cap"+i,ModelPartBuilder.create().uv(0,0)
                    .cuboid(-.42f,-2.56f,-.53f,.84f,.42f,1.56f),antenna);
            var hinge=ModelTransform.pivot(side*4.85f,.18f,-.45f);
            root.addChild("lightArm"+i,ModelPartBuilder.create().uv(0,0)
                    .cuboid(-1.03f,-1.3f,-2.15f,2.06f,2.6f,4.5f)
                    .cuboid(-.74f,-.91f,-2.55f,1.48f,1.82f,.42f)
                    .cuboid(-.77f,-.9f,2.32f,1.54f,1.8f,.55f),hinge);
            root.addChild("spot"+i,ModelPartBuilder.create().uv(0,0)
                    .cuboid(-.59f,-.68f,-2.68f,1.18f,1.36f,.15f),hinge);
        }
        return TexturedModelData.of(data,64,64);
    }

    @Override public void setAngles(SupporterEntity entity,float limb,float distance,float age,float headYaw,float headPitch) {
        awake=entity.isAlive();
        guiding=entity.guiding()&&awake;
        lit=entity.lighting()&&awake;
        upgraded=entity.upgraded();
        hover=awake?.012f*MathHelper.sin(age*.15f):0;
        pitch=MathHelper.clamp(headPitch,-70,70)*MathHelper.RADIANS_PER_DEGREE+(guiding?.12f:0);
        bank=MathHelper.clamp(headYaw,-30,30)*.004f;
        optics.pivotX=guiding?0:MathHelper.sin(age*.07f)*.49f;
        fan.yaw=age*(guiding?.52f:.22f);
        chevrons.pivotY=guiding?-.46f*MathHelper.sin(age*.31f):0;
        for(int i=0;i<2;i++) {
            arms[i].pitch=lamps[i].pitch=lit?.22f+.08f*MathHelper.sin(age*.1f):-.08f;
            arms[i].yaw=lamps[i].yaw=(1-2*i)*(lit?.23f:.04f);
        }
    }

    public static void preview(MatrixStack matrices, VertexConsumer out, int overlay) {
        var model = new SupporterModel(getTexturedModelData().createModel());
        model.awake = model.upgraded = model.lit = true;
        model.render(matrices, out, FULL, overlay, -1);
    }

    @Override public void render(MatrixStack m,VertexConsumer out,int light,int overlay,int color) {
        m.push();
        m.translate(0,1.501f-.325f+hover,0);
        m.multiply(RotationAxis.POSITIVE_X.rotation(pitch));
        m.multiply(RotationAxis.POSITIVE_Z.rotation(bank));
        int a=color&0xff000000;
        for(var panel:fairing)panel.emit(m.peek(),out,light,overlay,a);
        paint(chassis,m,out,light,overlay,a,GRAPHITE);
        paint(markings,m,out,light,overlay,a,IVORY);
        paint(fan,m,out,light,overlay,a,STEEL);
        paint(optics,m,out,awake?FULL:light,overlay,a,awake?(guiding?MINT:CYAN):STEEL);
        paint(chevrons,m,out,guiding?FULL:light,overlay,a,guiding?MINT:STEEL);
        if(upgraded) {
            paint(rails,m,out,light,overlay,a,IVORY);
            paint(beacons,m,out,awake?FULL:light,overlay,a,awake?CYAN:STEEL);
        }
        for(int i=0;i<2;i++){
            paint(arms[i],m,out,light,overlay,a,STEEL);
            paint(lamps[i],m,out,lit?FULL:light,overlay,a,lit?0xfffff5c2:GRAPHITE);
        }
        m.pop();
    }
    private static void paint(ModelPart part,MatrixStack m,VertexConsumer out,int light,int overlay,int alpha,int rgb){
        part.render(m,out,light,overlay,alpha|(rgb&0xffffff));
    }
    private record Panel(Vector3f a,Vector3f b,Vector3f c,Vector3f d,Vector3f normal,int paint){
        void emit(MatrixStack.Entry entry,VertexConsumer out,int light,int overlay,int alpha){
            vertex(entry,out,a,light,overlay,alpha);vertex(entry,out,b,light,overlay,alpha);
            vertex(entry,out,c,light,overlay,alpha);vertex(entry,out,d,light,overlay,alpha);
        }
        void vertex(MatrixStack.Entry entry,VertexConsumer out,Vector3f p,int light,int overlay,int alpha) {
            out.vertex(entry,p.x,p.y,p.z).color(alpha|(paint&0xffffff)).texture(.5f,.5f)
                    .overlay(overlay).light(light).normal(entry,normal.x,normal.y,normal.z);
        }
    }
    private static Panel[] bake() {
        var panels=new ArrayList<Panel>();
        float[] width={2.89f,3.58f,4.12f,4.12f,4.12f,3.51f,2.42f};
        float[] height={1.42f,2.23f,2.88f,2.88f,2.88f,2.55f,1.7f};
        float[] depth={-3.68f,-3.68f,-2.72f,.7f,1.25f,2.96f,3.94f};
        int[] paint={0xffffdc63,GOLD,GOLD,STEEL,GOLD,0xffd98a20};
        int[] x={2,3,3,2,-2,-3,-3,-2},y={-3,-2,2,3,3,2,-2,-3};
        Vector3f[][] rings=new Vector3f[depth.length][8];
        for(int j=0;j<depth.length;j++)for(int i=0;i<8;i++){
            rings[j][i]=new Vector3f(width[j]*x[i]/3,height[j]*y[i]/3,depth[j]).mul(1/16f);
        }
        for(int j=0;j<paint.length;j++)for(int i=0;i<8;i++){
            int next=(i+1)%8;
            var a=rings[j][i];var b=rings[j][next];var c=rings[j+1][next];var d=rings[j+1][i];
            var n=new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a)).normalize();
            panels.add(new Panel(a,b,c,d,n,paint[j]));
        }
        return panels.toArray(Panel[]::new);
    }
}
