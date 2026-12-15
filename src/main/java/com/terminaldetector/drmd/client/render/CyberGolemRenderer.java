package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.enclave.CyberGolemKind;
import com.terminaldetector.drmd.world.enclave.CyberGolems;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.IronGolemEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import java.util.EnumSet;

/** A fitted shell on the live golem skeleton. Each part follows its original
 * pivot, including the flower offering, attack, walk, local gravity and death pose. */
public final class CyberGolemRenderer {
    private CyberGolemRenderer() {}

    public static final Identifier TEXTURE = Identifier.of(DescentMod.MOD_ID,"textures/entity/cyber_golem.png");
    private static final int BASALT = 0xff2b3045, SEAL = 0xff131626, COPPER = 0xffed9960, BONE = 0xffe6e9df;
    private static final RotationAxis X = RotationAxis.POSITIVE_X, Y = RotationAxis.POSITIVE_Y, Z = RotationAxis.POSITIVE_Z;
    private record Palette(int shell, int trim, int light) {}
    private static final Palette SCOUT = new Palette(0xff6daaa5, BONE, 0xff5bffcd);
    private static final Palette WARDEN = new Palette(BONE, 0xffe38b3c, 0xff7deaff);
    private static final Palette ARCHON = new Palette(0xff4c4368, 0xffb9a0ec, 0xffec65ff);

    // Each of the first 31 cells has a purpose drawn unwrap in scripts/art/cyber_golem.py.
    // Cell 31 is neutral crystal, shared by the optical strips.
    private static ModelPart.Cuboid part(int cell, int w, int h, int d) {
        return new ModelPart.Cuboid(cell%4*64,cell/4*32,-w*.5f,-h*.5f,-d*.5f,
                w,h,d,0,0,0,false,256,256,EnumSet.allOf(Direction.class));
    }

    private static final ModelPart.Cuboid
            CHEST = part(0,19,13,12), COLLAR = part(1,18,4,13), BELT = part(2,11,6,8),
            SHIN = part(3,7,12,6), BOOT = part(4,8,5,9), KNEE = part(5,6,6,3),
            HELM = part(6,9,11,9), MASK = part(7,10,4,2), CHIN = part(8,4,5,4),
            EAR = part(9,3,6,4), SHOULDER = part(10,8,8,10), BICEP = part(11,5,12,7),
            CUFF = part(12,7,11,9), FIST = part(13,7,5,8), BAND = part(14,8,3,10),
            MANTLE = part(15,10,10,13), FIN = part(16,4,17,3), PACK = part(17,5,11,6),
            SHIELD = part(18,9,16,5), CREST = part(19,2,10,3), LINK = part(20,5,2,2),
            SOCKET = part(21,6,6,2), BACK = part(22,12,10,4), STUD = part(23,3,3,2),
            CRYSTAL = part(24,4,6,4), CLAW = part(25,2,8,3), PLATE = part(26,6,9,2),
            BROW = part(27,5,2,3), NOZZLE = part(28,6,3,7), CHEEK = part(29,2,4,3),
            BRACE = part(30,7,2,3), POINT = part(31,2,2,1), GEM = part(31,4,4,2),
            SLIT = part(31,7,1,1), PIP = part(31,3,1,1), BAR = part(31,1,6,1),
            FEATHER = part(31,2,12,1), PLUME = part(31,3,6,3), HALO = part(31,4,1,1);

    public static void draw(IronGolemEntity golem, IronGolemEntityModel<?> model, float delta,
                            MatrixStack matrices, VertexConsumerProvider buffers, int light) {
        if (golem.isInvisible()) return;
        var kind = CyberGolems.kind(golem);
        if (kind == null) return;
        float swing = Math.clamp((golem.getAttackTicksLeft()-delta)*.1f,0f,1f);
        float pulse = MathHelper.sin(swing*(float)Math.PI);
        boolean flying = !golem.isOnGround() && !golem.isTouchingWater();
        var out = buffers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        var rig = new Rig(matrices,out,light,LivingEntityRenderer.getOverlay(golem,0),kind,
                golem.age + delta,pulse,flying);
        rig.render(model.getPart());
    }

    /** The bestiary uses the same parts with its own, unshared set of pivots. */
    public static void drawPreview(CyberGolemKind kind, MatrixStack matrices, VertexConsumer out, int light) {
        var root = IronGolemEntityModel.getTexturedModelData().createModel();
        root.getChild("right_arm").pitch = -.36f;
        root.getChild("left_arm").pitch = .12f;
        root.getChild("head").yaw = -.16f;
        root.getChild("right_leg").pitch = .16f;
        root.getChild("left_leg").pitch = -.16f;
        matrices.push();
        matrices.scale(1,-1,-1);
        matrices.translate(0,-2.5/16,0);
        new Rig(matrices,out,light,OverlayTexture.DEFAULT_UV,kind,14,.28f,true).render(root);
        matrices.pop();
    }

    private static final class Rig {
        private final MatrixStack m;
        private final VertexConsumer out;
        private final int light, overlay;
        private final float time, pulse;
        private final boolean flying;
        private final Palette p;

        Rig(MatrixStack m, VertexConsumer out, int light, int overlay, CyberGolemKind kind,
            float time, float pulse, boolean flying) {
            this.m=m;
            this.out=out;
            this.light=light;
            this.overlay=overlay;
            this.p=switch(kind) {
                case SCOUT -> SCOUT;
                case WARDEN -> WARDEN;
                case ARCHON -> ARCHON;
            };
            this.time=time;
            this.pulse=pulse;
            this.flying=flying;
        }

        void render(ModelPart root) {
            m.push();
            root.rotate(m);
            m.push();
            root.getChild("head").rotate(m);
            helmet();
            m.pop();
            m.push();
            root.getChild("body").rotate(m);
            torso();
            if (p==WARDEN) engines();
            if (p==ARCHON) orbit();
            m.pop();
            limbs(root,-1,"right_arm","right_leg");
            limbs(root,1,"left_arm","left_leg");
            m.pop();
        }

        private void helmet() {
            box(HELM,p.shell,0,-7,-1.5f);
            box(MASK,SEAL,0,-7,-6.4f);
            box(CHIN,BASALT,0,-3.2f,-6);
            glow(p==ARCHON ? POINT : SLIT,0,-7,-7.65f);
            for (int s=-1;s<=1;s+=2) {
                box(EAR,p.trim,s*4.8f,-7,0);
                box(CHEEK,p.shell,s*3.3f,-4.8f,-5.5f);
                m.push();
                move(s*2.4f,-9,-6);
                m.multiply(Z.rotation(-s*.22f));
                box(BROW,p.trim,0,0,0);
                m.pop();
                if (p==SCOUT) {
                    box(CLAW,BASALT,s*4.7f,-12,.5f);
                    glow(POINT,s*4.7f,-15,-1.2f);
                } else if (p==ARCHON) {
                    glow(PIP,s*3,-7,-7.6f);
                    m.push();
                    move(s*4.2f,-10,0);
                    m.multiply(Z.rotation(s*.45f));
                    box(CREST,p.trim,0,-4,0);
                    glow(BAR,0,-5,-1.65f);
                    m.pop();
                }
            }
            if (p==ARCHON) {
                box(CREST,BASALT,0,-14,-3.5f);
                glow(BAR,0,-16,-5.4f);
            }
        }

        private void torso() {
            box(CHEST,p.shell,0,4,-.5f);
            box(COLLAR,BASALT,0,-1,-.5f);
            box(BELT,BASALT,0,13,0);
            box(BACK,BASALT,0,4,6);
            for (int s=-1;s<=1;s+=2) {
                m.push();
                move(s*5,2,-6.7f);
                m.multiply(Z.rotation(-s*.42f));
                box(BRACE,p.trim,0,0,0);
                glow(PIP,0,0,-1.7f);
                m.pop();
                box(STUD,COPPER,6*s,8,-6.5f);
                glow(BAR,3*s,4,8.25f);
            }
            m.push();
            move(0,5,-7);
            m.multiply(Z.rotationDegrees(45));
            box(SOCKET,SEAL,0,0,0);
            float scale = 1+pulse*.26f+.06f*MathHelper.sin(time*.15f);
            m.scale(scale,scale,scale);
            glow(GEM,0,0,-1.4f);
            box(POINT,BONE,0,0,-2.45f);
            m.pop();
        }

        private void limbs(ModelPart root, int side, String arm, String leg) {
            m.push();
            root.getChild(leg).rotate(m);
            box(SHIN,BASALT,-.5f,3,-.5f);
            box(BOOT,p.shell,-.5f,10.6f,-1.3f);
            box(KNEE,p.trim,-.5f,2,-3.8f);
            glow(PIP,-.5f,2,-5.45f);
            m.pop();
            m.push();
            root.getChild(arm).rotate(m);
            move(side*11,0,0);
            box(BICEP,BASALT,0,9,0);
            box(p==WARDEN ? MANTLE : SHOULDER,p.shell,side*1.6f,1,0);
            box(BAND,p.trim,side*.6f,5,0);
            glow(PIP,side*1.6f,1,p==WARDEN ? -6.75f : -5.4f);
            box(CUFF,p.shell,side*.3f,19,0);
            box(BAND,BASALT,side*.3f,14,0);
            box(FIST,BASALT,0,25.4f,0);
            box(PLATE,p.trim,0,19.8f,-4.5f);
            glow(BAR,0,20,-5.75f);
            if (p==WARDEN) {
                m.multiply(Y.rotation(-side*.72f));
                box(SHIELD,p.shell,0,18,-7);
                box(SOCKET,BASALT,0,18,-9.75f);
                glow(GEM,0,18,-11);
            } else if (p==SCOUT) {
                for (int i=-1;i<=1;i++) {
                    box(CLAW,p.trim,i*2.35f,25+pulse*2,-4.25f);
                    glow(POINT,i*2.35f,27+pulse*2,-5.95f);
                }
            } else {
                m.push();
                move(side*3,2,0);
                m.multiply(Z.rotation(side*.54f));
                box(CREST,p.trim,0,-5,0);
                glow(BAR,0,-7,-1.65f);
                m.pop();
            }
            m.pop();
        }

        private void engines() {
            // Twin vanes retract on the ground. They pivot at the backpack, free of the shoulders.
            for (int s=-1;s<=1;s+=2) {
                box(PACK,p.trim,s*5,3,9);
                box(NOZZLE,BASALT,s*5,9,9);
                if (flying) {
                    m.push();
                    move(s*5,10,9);
                    m.scale(1,.85f+.16f*MathHelper.sin(time*.79f+s),1);
                    glow(PLUME,0,3,0);
                    m.pop();
                }
                for (int i=0;i<2;i++) {
                    m.push();
                    move(s*7,3,9+i*3.5f);
                    float angle = (flying ? 1.3f : .39f) + i*.39f + .06f*MathHelper.sin(time*.12f);
                    m.multiply(Z.rotation(angle*s));
                    box(FIN,i==0 ? p.trim : p.shell,0,-8,0);
                    glow(FEATHER,0,-8,-1.75f);
                    m.pop();
                }
            }
            m.push();
            move(0,-7,11);
            m.multiply(Z.rotation(time*.028f));
            for (int i=0;i<12;i++) {
                m.multiply(Z.rotationDegrees(30));
                box(LINK,i%3==0 ? COPPER : BASALT,0,-11,0);
                glow(HALO,0,-11,-1.3f);
            }
            m.pop();
        }

        private void orbit() {
            m.push();
            move(0,-6,2);
            m.multiply(Y.rotation(time*.034f));
            for (int i=0;i<5;i++) {
                m.multiply(Y.rotationDegrees(72));
                m.push();
                move(19+pulse*3,-4+3*MathHelper.sin(time*.105f+2.5f*i),0);
                m.multiply(Y.rotation(time*.1f));
                m.multiply(Z.rotationDegrees(45));
                box(CRYSTAL,BASALT,0,0,0);
                glow(GEM,0,0,-1.5f);
                glow(GEM,0,0,1.5f);
                glow(POINT,0,5,0);
                m.pop();
            }
            m.pop();
        }

        private void move(float x,float y,float z) {
            m.translate(x/16f,y/16f,z/16f);
        }

        private void box(ModelPart.Cuboid part,int tint,float x,float y,float z) {
            move(x,y,z);
            part.renderCuboid(m.peek(),out,light,overlay,tint);
            move(-x,-y,-z);
        }

        private void glow(ModelPart.Cuboid part,float x,float y,float z) {
            move(x,y,z);
            part.renderCuboid(m.peek(),out,LightmapTextureManager.MAX_LIGHT_COORDINATE,OverlayTexture.DEFAULT_UV,p.light);
            move(-x,-y,-z);
        }
    }
}
