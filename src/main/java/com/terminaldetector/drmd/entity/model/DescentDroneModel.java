package com.terminaldetector.drmd.entity.model;

import net.minecraft.client.model.*;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;

/** Role-bound panels in play. Keep the original named nodes for baked-layer consumers. */
public class DescentDroneModel<T extends Entity> extends EntityModel<T> {
	private final ModelPart root;
    private com.terminaldetector.drmd.ai.AiRole role;
    private com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Slot escort;
    private float clock,pulse,thrust;
    private int wear,emitted,clamps;
    private boolean detail=true,powered,chipped;
    public void detail(boolean detail){this.detail=detail;}
    public int emittedPanels(){return emitted;}

	public DescentDroneModel(ModelPart root) {
		this.root = root;
	}

	public static TexturedModelData getTexturedModelData() {
		return getTexturedModelData(false);
	}

	public static TexturedModelData getLowPolyTexturedModelData() {
		return getTexturedModelData(true);
	}

	private static TexturedModelData getTexturedModelData(boolean coarse) {
		ModelData data = new ModelData();
		ModelPartData root = data.getRoot();
		root.addChild("core", ModelPartBuilder.create()
						.uv(0, 0).cuboid(-3f, -3f, -3f, 6f, 6f, 6f),
				ModelTransform.pivot(0, 0, 0));
		// Empty nodes preserve the original counter-rotating rig in the coarse asset.
		root.addChild("spar_n", coarse?ModelPartBuilder.create():ModelPartBuilder.create()
						.uv(0, 12).cuboid(-1f, -1f, -8f, 2f, 2f, 5f),
				ModelTransform.pivot(0, 0, 0));
		root.addChild("spar_s", coarse?ModelPartBuilder.create():ModelPartBuilder.create()
						.uv(0, 12).cuboid(-1f, -1f, 3f, 2f, 2f, 5f),
				ModelTransform.pivot(0, 0, 0));
		root.addChild("spar_e", ModelPartBuilder.create()
						.uv(16, 12).cuboid(3f, -1f, -1f, 5f, 2f, 2f),
				ModelTransform.pivot(0, 0, 0));
		root.addChild("spar_w", ModelPartBuilder.create()
						.uv(16, 12).cuboid(-8f, -1f, -1f, 5f, 2f, 2f),
				ModelTransform.pivot(0, 0, 0));
		root.addChild("eye", ModelPartBuilder.create()
						.uv(0, 20).cuboid(-1.5f, -1.5f, -4.5f, 3f, 3f, 2f),
				ModelTransform.pivot(0, 0, 0));
		return TexturedModelData.of(data, 64, 64);
	}

	@Override
	public void setAngles(T entity, float limbAngle, float limbDistance, float animationProgress, float headYaw, float headPitch) {
		role=null;
        emitted=0;
        if(entity instanceof com.terminaldetector.drmd.entity.DroneEntity drone){
            role=drone.getRole();
            escort=drone.escortFrame();
            clock=animationProgress+drone.getId();
            wear=drone.moduleState();
            clamps=drone.loadedClamps();
            powered=drone.isAlive()&&!drone.isAiDisabled();
            pulse=powered?drone.workPulse(net.minecraft.util.math.MathHelper.clamp(animationProgress-drone.age,0,1)):0;
            chipped=drone.getHealth()<drone.getMaxHealth()*.7f||role.armor>0&&drone.getDroneArmor()<=0;
            double x=drone.getX()-drone.prevX,y=drone.getY()-drone.prevY,z=drone.getZ()-drone.prevZ;
            thrust=(float)Math.min(1,Math.sqrt(x*x+y*y+z*z)*2);
            return;
        }
        // The complete hull attitude is applied once by setupTransforms, including pitch.
		root.yaw = 0;
		root.pitch = 0;
		float spin = animationProgress * 0.15f;
		var n = root.getChild("spar_n");
		var s = root.getChild("spar_s");
		n.roll = spin;
		s.roll = -spin;
	}

	@Override
	public void render(MatrixStack matrices, VertexConsumer vertices, int light, int overlay, int color) {
		if(role==null){root.render(matrices,vertices,light,overlay,color);return;}
        emitted=0;
        for(int part=0;part<5;part++)emitted+=com.terminaldetector.drmd.client.render.DronePanels.draw(
            part,role,escort,wear,clamps,detail,powered,chipped,clock,pulse,thrust,matrices.peek(),vertices,light,overlay,color);
	}
}
