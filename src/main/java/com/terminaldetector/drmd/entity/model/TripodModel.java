package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.entity.mob.TripodEntity;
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
    private static final String[] KITS={"skimmer","bastion","outriggers","citadel"};
    private static final TripodMantle[] SHELL=new TripodMantle[8];
    static {
        for(int i=0;i<4;i++) {
            SHELL[i]=new TripodMantle(i,24);
            SHELL[i+4]=new TripodMantle(i,9);
        }
    }
    private final ModelPart root, chassis, neck, head, ray;
    private final Leg[] legs=new Leg[3];
    private int type;
    private boolean distant;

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
        for(int i=0;i<4;i++) chassis.getChild(KITS[i]).visible=i==type;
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
        for(int s:new int[]{-1,1}) {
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
        private final float spoke;
        private float damage;
        Leg(ModelPart root,int index) {
            this.index=index;
            spoke=(float)(index*Math.PI*2/3);
            hip=root.getChild("hip"+index); upper=hip.getChild("upper"+index);
            thigh=upper.getChild("shaft"); lower=upper.getChild("lower"+index);
            shin=lower.getChild("shaft"); ankle=lower.getChild("ankle"); sole=ankle.getChild("sole");
        }
        void pose(TripodEntity actor,float radius,float phase,float gait,boolean folded) {
            damage=actor.legDamage(index);
            boolean braced=(actor.supportMask() & (1<<index))!=0;
            float lift=0;
            // One third of the stride per swing, with the other two legs braced.
            if(!folded && actor.supportMask()==7) {
                float pulse=Math.max(0,2*MathHelper.cos(phase+spoke)-1);
                lift=pulse*pulse*gait*2.4f;
            }
            float offset=folded?0:100*actor.footOffset(index)/actor.getHeight();
            if(damage>=1) offset=5;
            // The two telescoping links join the same three contact nodes as TripodParts.
            // A raised foot takes 45% of the surface displacement into the knee.
            float reach=radius-HIP, knee=radius*1.04f-HIP;
            float upperY=23-.45f*offset-.55f*lift;
            float lowerY=31-.55f*offset-.45f*lift;
            float top=(float)Math.hypot(knee,upperY);
            float bottom=(float)Math.hypot(reach-knee,lowerY);
            upper.pitch=(float)Math.atan2(knee,upperY);
            lower.pitch=(float)Math.atan2(reach-knee,lowerY)-upper.pitch;
            thigh.yScale=top/UPPER; lower.pivotY=top;
            shin.yScale=bottom/LOWER; ankle.pivotY=bottom;
            ankle.pitch=-lower.pitch-upper.pitch;
            sole.pitch=sole.roll=0;
            if(braced && !folded && lift<.1f) {
                Vec3d n=actor.supportNormal(index);
                if(ActorFrames.active(actor)) n=ActorFrameMath.toLocal(n,ActorFrames.up(actor));
                double a=spoke+Math.toRadians(actor.bodyYaw);
                double x=Math.cos(a)*n.x+Math.sin(a)*n.z;
                double z=Math.sin(a)*n.x-Math.cos(a)*n.z;
                sole.roll=(float)Math.atan2(x,n.y);
                sole.pitch=(float)-Math.asin(Math.clamp(z,-1.,1.));
            } else if(folded) sole.pitch=.65f;
            if(damage>.45f) thigh.getChild("plate").visible=false;
            if(damage>.7f) shin.getChild("brace").visible=false;
        }
        void render(MatrixStack matrices, VertexConsumer out,int light,int overlay,int color) {
            if(damage>0) {
                int r=(int)(((color>>16)&255)*(1-.38f*damage));
                int g=(int)(((color>>8)&255)*(1-.84f*damage));
                int b=(int)((color&255)*(1-.89f*damage));
                color=(color&0xff000000)|(r<<16)|(g<<8)|b;
            }
            hip.render(matrices,out,light,overlay,color);
        }
    }

    @Override public void setAngles(TripodEntity entity,float limbAngle,float limbDistance,
                                    float animationProgress,float headYaw,float headPitch) {
        type=entity.tripodClass().ordinal();
        applyVariant(root,type);
        boolean folded=entity.isStowed();
        float charge=folded?0:entity.getChargeLevel();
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
        float radius=folded?(.14f*55/.64f):(float)(entity.tripodClass().footRadius()*100/entity.tripodClass().height());
        float gait=MathHelper.clamp(limbDistance,0,1)*(1-charge*.9f);
        float phase=limbAngle*(.46f-.065f*type);
        for(var leg:legs) leg.pose(entity,radius,phase,gait,folded);
    }

    public static void drawWreckMantle(int type,MatrixStack matrices,VertexConsumer out,int light,int overlay,int colour) {
        SHELL[type].render(matrices,out,light,overlay,colour);
    }

    @Override public void render(MatrixStack matrices, VertexConsumer out,int light,int overlay,int color) {
        // The vanilla living renderer translates -1.501 before drawing a 24-unit pivot.
        matrices.push();
        matrices.translate(0,.001f,0);
        chassis.render(matrices,out,light,overlay,color);
        matrices.push();
        chassis.rotate(matrices);
        SHELL[type+(distant?4:0)].render(matrices,out,light,overlay,color);
        matrices.pop();
        for(var leg:legs) leg.render(matrices,out,light,overlay,color);
        matrices.pop();
    }
}
