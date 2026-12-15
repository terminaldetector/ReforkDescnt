package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.entity.mob.TripodPose;
import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Copper walkers. One model unit is one percent of deployed height, +Y points down.
 * The support probes, damage rig and this model share the same angular order. */
public final class TripodModel extends EntityModel<TripodEntity> {
    private static final float FLOOR=24, HIP=11.5f, UPPER=26, LOWER=33;
    private static final String[] KITS={"skimmer","bastion","outriggers","citadel","flight"};
    private static final TripodMantle[] SHELL=new TripodMantle[KITS.length*2];
    static {
        for(int i=0;i<KITS.length;i++) {
            SHELL[i]=new TripodMantle(i,24);
            SHELL[i+KITS.length]=new TripodMantle(i,9);
        }
    }
    private final ModelPart root, chassis, neck, head, ray;
    private final Leg[] legs=new Leg[3];
    private int type;
    private boolean distant;
    private float optics,port,starboard;
    private boolean powered;

    public TripodModel(ModelPart root) {
        this.root=root;
        chassis=root.getChild("chassis"); neck=chassis.getChild("neck");
        head=neck.getChild("head"); ray=head.getChild("ray");
        for(int i=0;i<3;i++) legs[i]=new Leg(root,i);
    }

    public void setDistant(boolean distant) {this.distant=distant;}

    /** A wreck uses its own baked copy of these same shoulder modules and leg fairings. */
    public static void applyVariant(ModelPart root, int type) {
        var chassis=root.getChild("chassis");
        for(int i=0;i<KITS.length;i++) chassis.getChild(KITS[i]).visible=i==type;
        if(type==4){
            chassis.getChild("flight").getChild("engine-1").getChild("jet").visible=false;
            chassis.getChild("flight").getChild("engine1").getChild("jet").visible=false;
        }
        for(int i=0;i<3;i++) {
            var upper=root.getChild("hip"+i).getChild("upper"+i);
            upper.getChild("shaft").getChild("plate").visible=type>=1;
            upper.getChild("lower"+i).getChild("shaft").getChild("brace").visible=type>=2;
        }
    }

    private static ModelPartData part(ModelPartData parent,String name,ModelPartBuilder mesh,float x,float y,float z) {
        return parent.addChild(name,mesh,ModelTransform.pivot(x,y,z));
    }
    private static ModelPartBuilder mesh(){return ModelPartBuilder.create();}

    public static TexturedModelData getTexturedModelData() {
        ModelData data=new ModelData();
        ModelPartData root=data.getRoot();
        var chassis=part(root,"chassis",mesh()
            .uv(0,0).cuboid(-14,-10,-10,28,12,20)
            .uv(0,32).cuboid(-10,-16,-7,20,6,14)
            .uv(0,52).cuboid(-11,2,-8,22,4,16)
            .uv(68,28).cuboid(-8,-8,8,16,10,4)
            .uv(0,72).cuboid(-3.5f,8,-3.5f,7,5,7),0,FLOOR-69,0);
        // Articulated sensor mast and independently elevated optical carriage.
        var neck=part(chassis,"neck",mesh()
            .uv(96,0).cuboid(-2.5f,-15,-2.5f,5,15,5)
            .uv(96,26).cuboid(-3,-11,-3.5f,6,6,6),0,-12,-6);
        var head=part(neck,"head",mesh()
            .uv(96,42).cuboid(-5,-5,-5,10,10,10)
            .uv(68,44).cuboid(-3.5f,-3.5f,-7,7,7,3),0,-15,0);
        part(head,"ray",mesh().uv(112,0).cuboid(-1.5f,-1.5f,-13,3,3,10)
            .uv(112,16).cuboid(-2.5f,-2.5f,-16,5,5,4),0,0,-4);
        // Compact swept vanes, sloped armoured cheeks, twin energy banks, segmented crown.
        var light=part(chassis,KITS[0],mesh(),0,0,0);
        var medium=part(chassis,KITS[1],mesh(),0,0,0);
        var heavy=part(chassis,KITS[2],mesh(),0,0,0);
        var colossus=part(chassis,KITS[3],mesh(),0,0,0);
        var flight=part(chassis,KITS[4],mesh(),0,0,0);
        for(int s:new int[]{-1,1}) {
            part(flight,"beam"+s,mesh().uv(68,0).cuboid(-8,-2,-6,16,4,12),s*21,-3,0);
            var fan=part(flight,"engine"+s,mesh().uv(0,0).cuboid(-7,-10,-8,14,18,16)
                .uv(68,28).cuboid(-8,-12,-6,16,4,12)
                .uv(0,52).cuboid(-6,8,-6,12,4,12)
                .uv(28,72).cuboid(-5,12,-5,10,3,10),s*32,-2,0);
            part(fan,"cowl",mesh().uv(0,32).cuboid(-6,-14,-8,12,3,16)
                .uv(96,42).cuboid(-5,-11,-10,10,10,4),0,0,0);
            part(fan,"jet",mesh().uv(80,4).cuboid(-3,0,-3,6,6,6),0,15,0);
            for(int j=0;j<3;j++)
                part(fan,"vane"+j,mesh().uv(28,72).cuboid(-1,-1,-7,2,2,14),s*7,j*4-5,0);
            light.addChild("foil"+s,mesh().uv(68,0).cuboid(-8,-1.5f,-6,16,3,12),
                ModelTransform.of(11*s,-5,4,.18f,-s*.46f,-s*.26f));
            medium.addChild("shield"+s,mesh().uv(0,0).cuboid(-4,-6,-10,8,12,20)
                .uv(96,42).cuboid(-4,-4,-14,8,8,8),
                ModelTransform.of(18*s,-3,0,.18f,.06f*s,-s*.28f));
            heavy.addChild("spar"+s,mesh().uv(68,0).cuboid(-8,-1.5f,-6,16,3,12),
                ModelTransform.of(16*s,-1,0,0,0,-s*.23f));
            part(heavy,"capacitor"+s,mesh().uv(96,0).cuboid(-2.5f,-12,-2.5f,5,20,5)
                .uv(96,42).cuboid(-5,-15,-5,10,10,10)
                .uv(0,72).cuboid(-3.5f,4,-3.5f,7,5,7),22*s,-4,1);
            colossus.addChild("mantle"+s,mesh().uv(0,0).cuboid(-8,-6,-10,16,12,20)
                .uv(68,28).cuboid(-8,-9,-4,16,10,4),
                ModelTransform.of(20*s,-4,0,0,0,-s*.19f));
            for(int row=0;row<3;row++) {
                colossus.addChild("gill"+s+"_"+row,mesh().uv(0,72).cuboid(-3.5f,-2.5f,-4,7,5,7),
                    ModelTransform.of(s*(16+row*4),-2-row,-10,.21f,0,-s*.12f));
                colossus.addChild("arc"+s+"_"+row,mesh().uv(96,0).cuboid(-2.5f,-14,-2.5f,5,15,5),
                    ModelTransform.of(16*s,-8,1+row*5,-.36f-.14f*row,0,s*.13f));
            }
        }
        for(int i=0;i<3;i++) {
            float a=(float)(Math.PI*2*i/3);
            // The severed socket stays on the chassis. The entire pivot, both
            // actuator links and sole leave with the physical knee assembly.
            chassis.addChild("socket"+i,mesh().uv(28,72).cuboid(-3,0,-3,6,3,6)
                .uv(44,72).cuboid(-2,3,-2,4,2,4)
                .uv(96,0).cuboid(-2,5,-1,1,2,1)
                .uv(96,0).cuboid(1,5,0,1,3,1),
                ModelTransform.of(HIP*MathHelper.sin(a),6,HIP*MathHelper.cos(a),0,a,0));
            var hip=root.addChild("hip"+i,mesh().uv(0,72).cuboid(-3.5f,-3,-3.5f,7,5,7)
                .uv(68,28).cuboid(-4,-10,-4,8,10,4),
                ModelTransform.of(HIP*MathHelper.sin(a),FLOOR-57,HIP*MathHelper.cos(a),0,a,0));
            var upper=part(hip,"upper"+i,mesh(),0,0,0);
            var strut=part(upper,"shaft",mesh().uv(28,72).cuboid(-2,0,-2,4,22,4)
                .uv(44,72).cuboid(-2.5f,21,-2.5f,5,5,5),0,0,0);
            part(strut,"plate",mesh().uv(96,0).cuboid(-2.5f,2,-1,5,15,5),0,0,0);
            var lower=part(upper,"lower"+i,mesh().uv(0,72).cuboid(-3.5f,-2.5f,-3.5f,7,5,7),0,UPPER,0);
            var shin=part(lower,"shaft",mesh().uv(64,72).cuboid(-1.5f,0,-1.5f,3,24,3)
                .uv(28,72).cuboid(-2,22,-2,4,11,4),0,0,0);
            part(shin,"brace",mesh().uv(28,72).cuboid(-2,1,0,4,21,4)
                .uv(44,72).cuboid(-2.5f,18,-.5f,5,5,5),0,0,0);
            var ankle=part(lower,"ankle",mesh().uv(44,72).cuboid(-2.5f,-3,-2.5f,5,5,5),0,LOWER,0);
            part(ankle,"sole",mesh().uv(76,72).cuboid(-4,-3,-5,8,3,10)
                .uv(76,86).cuboid(-5,-2,2,3,2,5)
                .uv(92,86).cuboid(2,-2,2,3,2,5),0,3,0);
        }
        return TexturedModelData.of(data,128,128);
    }

    private static final class Leg {
        private final int index;
        private final ModelPart hip, upper, thigh, lower, shin, ankle, sole;

        private float damage;
        Leg(ModelPart root,int index) {
            this.index=index;

            hip=root.getChild("hip"+index); upper=hip.getChild("upper"+index);
            thigh=upper.getChild("shaft"); lower=upper.getChild("lower"+index);
            shin=lower.getChild("shaft"); ankle=lower.getChild("ankle"); sole=ankle.getChild("sole");
        }
        void pose(TripodEntity actor,float fraction,boolean folded) {
            hip.visible=!actor.legDetached(index);
            if(!hip.visible)return;
            damage=actor.legDamage(index);
            var pose=TripodPose.solve(actor,index,fraction);
            hip.pivotX=(float)pose.hip().x;
            hip.pivotY=FLOOR-(float)pose.hip().y;
            hip.pivotZ=(float)pose.hip().z;
            hip.yaw=(float)pose.yaw();
            var thighAxis=pose.knee().subtract(pose.hip());
            var shinAxis=pose.ankle().subtract(pose.knee());
            upper.pitch=(float)Math.atan2(Math.hypot(thighAxis.x,thighAxis.z),-thighAxis.y);
            lower.pitch=(float)Math.atan2(-Math.hypot(shinAxis.x,shinAxis.z),-shinAxis.y)-upper.pitch;
            lower.pivotY=(float)thighAxis.length();thigh.yScale=lower.pivotY/UPPER;
            ankle.pivotY=(float)shinAxis.length();shin.yScale=ankle.pivotY/LOWER;
            ankle.pitch=-lower.pitch-upper.pitch;
            sole.pitch=sole.roll=0;
            boolean braced=(actor.supportMask() & (1<<index))!=0;
            if(braced&&!folded&&damage<1){
                Vec3d n=actor.supportNormal(index);
                if(ActorFrames.active(actor))n=ActorFrameMath.toLocal(n,ActorFrames.up(actor));
                double a=hip.yaw+Math.toRadians(actor.bodyYaw);
                double x=Math.cos(a)*n.x+Math.sin(a)*n.z;
                double z=Math.sin(a)*n.x-Math.cos(a)*n.z;
                sole.roll=(float)Math.atan2(x,n.y);
                sole.pitch=(float)-Math.asin(Math.clamp(z,-1.,1.));
            }else if(folded||damage>=1)sole.pitch=.65f;
            if(damage>.45f) thigh.getChild("plate").visible=false;
            if(damage>.7f) shin.getChild("brace").visible=false;
        }
        void render(MatrixStack matrices, VertexConsumer out,int light,int overlay,int color,boolean detail,int variant) {
            if(!hip.visible)return;
            if(damage>0) {
                int r=(int)(((color>>16)&255)*(1-.38f*damage));
                int g=(int)(((color>>8)&255)*(1-.84f*damage));
                int b=(int)((color&255)*(1-.89f*damage));
                color=(color&0xff000000)|(r<<16)|(g<<8)|b;
            }
            hip.render(matrices,out,light,overlay,color);
            if(!detail)return;
            matrices.push();
            hip.rotate(matrices);
            upper.rotate(matrices);
            matrices.push();
            thigh.rotate(matrices);
            TripodArmour.draw(variant,false,damage,matrices,out,light,overlay,color);
            matrices.pop();
            lower.rotate(matrices);
            shin.rotate(matrices);
            TripodArmour.draw(variant,true,damage,matrices,out,light,overlay,color);
            matrices.pop();
        }
    }

    @Override public void setAngles(TripodEntity entity,float limbAngle,float limbDistance,
                                    float animationProgress,float headYaw,float headPitch) {
        type=entity.tripodClass().ordinal();
        applyVariant(root,type);
        boolean folded=entity.isStowed();
        float fraction=MathHelper.clamp(animationProgress-entity.age,0,1);
        float charge=folded?0:entity.getChargeLevel();
        optics=entity.moduleWear(0);
        port=entity.moduleWear(-1);
        starboard=entity.moduleWear(1);
        powered=entity.isAlive()&&!folded;
        chassis.pivotY=FLOOR-69-entity.heave(fraction);
        float yaw=folded?0:(float)Math.toRadians(MathHelper.clamp(headYaw,-60,60));
        float pitch=folded?0:(float)Math.toRadians(MathHelper.clamp(headPitch,-40,40));
        chassis.pitch=folded?0:-entity.tiltX();
        chassis.roll=folded?0:entity.tiltZ();
        neck.yaw=yaw*.55f;
        neck.pitch=folded?-.85f:.4f+pitch*.18f-charge*.12f;
        head.yaw=yaw*.45f;
        head.pitch=folded?.9f:-neck.pitch+pitch*.62f;
        ray.pitch=pitch*.38f;
        ray.pivotZ=-4-charge*2;
        ray.xScale=ray.yScale=1+charge*.24f;
        var kit=chassis.getChild(KITS[type]);
        // Pivot the visible working modules, leaving articulated hardpoints behind on failure.
        for(int side=-1;side<=1;side+=2){
            float wear=side<0?port:starboard;
            switch(type){
                case 0 -> {
                    var foil=kit.getChild("foil"+side);
                    foil.visible=wear<1;
                    foil.roll=-side*(.26f+.21f*limbDistance+.73f*wear);
                    foil.pitch=.18f+.26f*charge-.63f*wear;
                }
                case 1 -> {
                    var plate=kit.getChild("shield"+side);
                    plate.visible=wear<1;
                    plate.roll=-side*(.28f+.15f*charge+.36f*wear);
                    plate.pitch=.18f+wear*.53f;
                }
                case 2 -> {
                    var bank=kit.getChild("capacitor"+side);
                    bank.visible=wear<1;
                    bank.pivotY=-4-charge*3+wear*4;
                    bank.roll=side*(.11f*charge+.48f*wear);
                }
                case 3 -> {
                    kit.getChild("mantle"+side).visible=wear<1;
                    for(int row=0;row<3;row++){
                        var vane=kit.getChild("gill"+side+"_"+row);
                        vane.visible=wear<1;
                        kit.getChild("arc"+side+"_"+row).visible=wear<1;
                        vane.pitch=.21f+charge*(.42f+.15f*row)-wear*.57f;
                        kit.getChild("arc"+side+"_"+row).pitch=-.36f-.14f*row-.15f*charge+wear*.4f;
                    }
                }
            }
        }
        if(type==4){
            for(int i=0;i<2;i++){
                int side=2*i-1;
                var pod=kit.getChild(i==0?"engine-1":"engine1");
                float wear=entity.engineWear(side);
                boolean on=entity.underThrust()&&wear<1;
                pod.getChild("cowl").visible=wear<.66f;
                var localVelocity=ActorFrameMath.toLocal(entity.getVelocity(),com.terminaldetector.drmd.entity.mob.TripodSupport.up(entity));
                double heading=Math.toRadians(entity.bodyYaw);
                pod.pitch=on?MathHelper.clamp((float)(localVelocity.z*Math.cos(heading)-localVelocity.x*Math.sin(heading)),-.31f,.31f):0;
                for(int j=0;j<3;j++)pod.getChild("vane"+j).pitch=on?.24f+.12f*charge:-.08f-wear*.36f;
                pod.roll=side*(on?.09f:.32f*wear);
                var plume=pod.getChild("jet");
                plume.visible=on;
                plume.yScale=(1-.5f*wear)*(1.3f+.3f*MathHelper.sin(animationProgress*1.6f+side));
            }
        }
        for(var leg:legs){
            chassis.getChild("socket"+leg.index).visible=entity.legDetached(leg.index);
            leg.pose(entity,fraction,folded);
        }
    }

    public static void drawWreckLink(ModelPart root,int index,int variant,float damage,
            MatrixStack matrices,VertexConsumer out,int light,int overlay,int colour){
        boolean lower=(index&1)==0;
        matrices.push();
        root.rotate(matrices);
        var limb=lower?root:root.getChild("upper"+(index-1)/2);
        if(!lower)limb.rotate(matrices);
        limb.getChild("shaft").rotate(matrices);
        TripodArmour.draw(variant,lower,damage,matrices,out,light,overlay,colour);
        matrices.pop();
    }

    public static void drawWreckMantle(int type,MatrixStack matrices,VertexConsumer out,int light,int overlay,int colour) {
        SHELL[type].render(matrices,out,light,overlay,colour);
    }

    @Override public void render(MatrixStack matrices, VertexConsumer out,int light,int overlay,int color) {
        // The vanilla living renderer translates -1.501 before drawing a 24-unit pivot.
        matrices.push();
        matrices.translate(0,.001f,0);
        neck.visible=false;
        try{chassis.render(matrices,out,light,overlay,color);}finally{neck.visible=true;}
        matrices.push();
        chassis.rotate(matrices);
        int opticTint=optics>=1?(color&0xff000000)|0x423736:color;
        neck.render(matrices,out,light,overlay,opticTint);
        SHELL[type+(distant?KITS.length:0)].render(matrices,out,light,overlay,color,powered,port,starboard,optics);
        matrices.pop();
        for(var leg:legs)leg.render(matrices,out,light,overlay,color,!distant,type);
        matrices.pop();
    }
}
