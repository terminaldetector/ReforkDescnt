package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.RagdollEntity;
import com.terminaldetector.drmd.entity.model.TripodWreckRig;
import com.terminaldetector.drmd.entity.model.TripodModel;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.OverlayTexture;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRig;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Quaternionf;

import java.util.List;

/** Draws every authoritative ragdoll segment as a separately transformed low-poly wreck part. */
public final class RagdollRenderer extends EntityRenderer<RagdollEntity> {
	private static final Identifier WHITE = Identifier.ofVanilla("textures/misc/white.png");

	private static final Identifier SHAPES=Identifier.ofVanilla("textures/entity/enderman/enderman.png");
    private final ModelPart[] infantry = new ModelPart[6];
    private static final Identifier TRIPOD = Identifier.of("drmd","textures/entity/tripod.png");
	private final ModelPart tripodRoot;
	private final ModelPart[] tripodParts = new ModelPart[7];
	private int tripodVariant = -1,tripodSections,tripodWear;

	public RagdollRenderer(EntityRendererFactory.Context context) {
		super(context);
		shadowRadius = .55f;
        var model=context.getPart(net.minecraft.client.render.entity.model.EntityModelLayers.ENDERMAN);
        var rig=com.terminaldetector.drmd.entity.model.ShapesWreckRig.create(1);
        for(int i=0;i<infantry.length;i++){
            var segment=rig.segments().get(i);
            var part=infantry[i]=model.getChild(segment.id());
            // Centre the private model part on the same OBB as the solver.
            part.pivotX=part.pivotZ=0;
            part.pivotY=i==0?-6:i==1?4:i<=3?-13:-15;
        }
		// Private baked copy. Live gait and charge animation never mutate a wreck.
		tripodRoot = context.getPart(TripodRenderer.LAYER);
		tripodParts[0] = tripodRoot.getChild("chassis");
		for (int leg=0; leg<3; leg++) {
			var hip = tripodRoot.getChild("hip"+leg);
			var lower = hip.getChild("upper"+leg).getChild("lower"+leg);
			hip.yaw = lower.yaw = (float)TripodWreckRig.yaw(leg);
			tripodParts[1+leg*2] = hip;
			tripodParts[2+leg*2] = lower;
		}
		for (var part:tripodParts) part.pivotX = part.pivotY = part.pivotZ = 0;
	}

	private void prepareTripod(int variant,int sections,int wear) {
        if(tripodVariant==variant&&tripodSections==sections&&tripodWear==wear)return;
        tripodVariant=variant;tripodSections=sections;tripodWear=wear;
		TripodModel.applyVariant(tripodRoot,variant);
		double radius=TripodWreckRig.radius(variant);
		double thigh=radius*1.04-11.5, shin=-.04*radius;
		for(int leg=0;leg<3;leg++) {
			var upper=tripodParts[1+leg*2].getChild("upper"+leg);
			var lower=tripodParts[2+leg*2];
            tripodParts[0].getChild("socket"+leg).visible=(sections&1<<leg)==0;
            float damage=((wear>>>(leg*8))&255)/255f;
            if(damage>.45f)upper.getChild("shaft").getChild("plate").visible=false;
            if(damage>.7f)lower.getChild("shaft").getChild("brace").visible=false;
			upper.pitch=(float)Math.atan2(thigh,23);
			upper.getChild("shaft").yScale=(float)(Math.hypot(thigh,23)/26);
			lower.pitch=(float)Math.atan2(shin,31);
			var ankle=lower.getChild("ankle");
			ankle.pitch=-lower.pitch;
			ankle.pivotY=(float)Math.hypot(shin,31);
			lower.getChild("shaft").yScale=ankle.pivotY/33;
		}
	}

	private void drawTripodPart(int index, RagdollRig.Segment segment, float scale,
			MatrixStack matrices, VertexConsumer vertices, int light) {
		var offset=TripodWreckRig.pivot(index,tripodVariant).scaled(scale).minus(segment.restPosition());
		matrices.translate(offset.x(),offset.y(),offset.z());
		float horizontal=TripodWreckRig.HORIZONTAL*scale;
		matrices.scale(horizontal,-TripodWreckRig.VERTICAL*scale,-horizontal);
		// A shin is parented to the thigh in the live model but drawn by its own joint here.
		ModelPart shin=index%2==1?tripodParts[index+1]:null;
		if (shin!=null) shin.visible=false;
		try {
            float wear=index==0?0:((tripodWear>>>(((index-1)/2)*8))&255)/255f;
            int tint=wear>=1?0xFF904623:0xFF997F72;
            tripodParts[index].render(matrices,vertices,light,OverlayTexture.DEFAULT_UV,tint);
            if(index==0)TripodModel.drawWreckMantle(tripodVariant,matrices,vertices,
                    light,OverlayTexture.DEFAULT_UV,tint);
            else TripodModel.drawWreckLink(tripodParts[index],index,tripodVariant,wear,
                    matrices,vertices,light,OverlayTexture.DEFAULT_UV,tint);
		} finally {
			if (shin!=null) shin.visible=true;
		}
	}

    /** Cubic air volumes have no terrain render section to certify Sodium's section occlusion.
     * Test the authoritative compound bounds directly; normal depth testing still hides walls. */
    @Override
    public boolean shouldRender(RagdollEntity entity, net.minecraft.client.render.Frustum frustum,
                                double cameraX, double cameraY, double cameraZ) {
        if (com.terminaldetector.drmd.world.access.CubicAvailability.backend(entity.getWorld())
                != com.terminaldetector.drmd.world.access.CubicAvailability.Backend.NATIVE_CUBIC)
            return super.shouldRender(entity, frustum, cameraX, cameraY, cameraZ);
        return entity.shouldRender(cameraX, cameraY, cameraZ)
                && (entity.ignoreCameraFrustum || frustum.isVisible(entity.getVisibilityBoundingBox().expand(.5)));
    }

	@Override
	public void render(RagdollEntity entity, float yaw, float tickDelta, MatrixStack matrices,
			VertexConsumerProvider consumers, int light) {
		List<RagdollEntity.RenderPart> previous = entity.previousRenderParts();
		List<RagdollEntity.RenderPart> current = entity.currentRenderParts();
		List<RagdollRig.Segment> segments = entity.rig().segments();
		int count = Math.min(segments.size(), Math.min(previous.size(), current.size()));
		VertexConsumer vertices = consumers.getBuffer(entity.airframe()!=null||entity.flightHullKind()!=null?
                RenderLayer.getEntityCutoutNoCull(DronePanels.SKIN):entity.shapesHull()?RenderLayer.getEntityCutoutNoCull(SHAPES):entity.tripodHull()?RenderLayer.getEntityCutoutNoCull(TRIPOD):RenderLayer.getEntitySolid(WHITE));

		if (entity.tripodHull()) prepareTripod(TripodWreckRig.variant(entity.hullScale()),entity.tripodSections(),entity.tripodWear());
		for (int i = 0; i < count; i++) {
			RagdollEntity.RenderPart a = previous.get(i);
			RagdollEntity.RenderPart b = current.get(i);
			RagdollRig.Segment segment = segments.get(i);
			matrices.push();
			matrices.translate(
					MathHelper.lerp(tickDelta, a.position().x(), b.position().x()),
					MathHelper.lerp(tickDelta, a.position().y(), b.position().y()),
					MathHelper.lerp(tickDelta, a.position().z(), b.position().z()));
			Quaternionf rotation = new Quaternionf(
					(float) a.rotation().x(), (float) a.rotation().y(),
					(float) a.rotation().z(), (float) a.rotation().w());
			rotation.slerp(new Quaternionf(
					(float) b.rotation().x(), (float) b.rotation().y(),
					(float) b.rotation().z(), (float) b.rotation().w()), tickDelta);
			matrices.multiply(rotation);

            if(entity.shapesHull()){
                float scale=entity.hullScale();
                matrices.scale(scale,-scale,-scale);
                infantry[i].render(matrices,vertices,light,OverlayTexture.DEFAULT_UV);
            }else if(entity.tripodHull()){
                drawTripodPart(TripodWreckRig.modelSlot(entity.tripodSections(),i),segment,entity.hullScale(),matrices,vertices,light);
            }else if(entity.airframe()!=null){
                matrices.translate(-segment.restPosition().x(),-segment.restPosition().y(),-segment.restPosition().z());
                float scale=entity.hullScale();matrices.scale(scale,scale,scale);
                DronePanels.draw(i,entity.airframe(),entity.escortFrame(),entity.airframeWear(),entity.loadedClamps(),
                    com.terminaldetector.drmd.ai.DroneFlightDetail.showSmallHullDetails(dispatcher.getSquaredDistanceToCamera(entity)),
                    false,true,0,0,0,matrices.peek(),vertices,light,OverlayTexture.DEFAULT_UV,0xffafa299);
            }else if(entity.flightHullKind()==null){
                int colour=i==0?0xFF33434B:(i%2==0?0xFF9B382E:0xFF6F2B2B);
                drawBox(vertices,matrices.peek(),(float)segment.halfExtents().x(),(float)segment.halfExtents().y(),(float)segment.halfExtents().z(),colour,light);
            }else{
                matrices.translate(-segment.restPosition().x(),-segment.restPosition().y(),-segment.restPosition().z());
                float scale=entity.hullScale();matrices.scale(scale,scale,scale);
                drawHull(entity.flightHullKind(),i,vertices,matrices.peek(),light);
            }
			matrices.pop();
		}
		super.render(entity, yaw, tickDelta, matrices, consumers, light);
	}

    private static void drawHull(com.terminaldetector.drmd.entity.FlightEnemyKind kind,int part,VertexConsumer vertices,MatrixStack.Entry entry,int light){
        var faces=com.terminaldetector.drmd.entity.model.FlightEnemyMesh.faces(kind);
        for(int i=0;i<faces.size();i++)if(com.terminaldetector.drmd.entity.model.FlightWreckRig.partForFace(kind,i)==part){
            var face=faces.get(i);var normal=face.normal();
            for(int j=0;j<4;j++){var p=face.vertices().get(Math.min(j,face.vertices().size()-1));vertices.vertex(entry,p.x(),p.y(),p.z()).color(0xff000000|(face.emissive()?0x292d30:face.rgb())).texture(face.panel().u(j,true),face.panel().v(j)).overlay(net.minecraft.client.render.OverlayTexture.DEFAULT_UV).light(light).normal(entry,normal.x(),normal.y(),normal.z());}
        }
    }

	private static void drawBox(VertexConsumer vertices, MatrixStack.Entry entry,
			float hx, float hy, float hz, int argb, int light) {
		float a = ((argb >>> 24) & 255) / 255f;
		float r = ((argb >>> 16) & 255) / 255f;
		float g = ((argb >>> 8) & 255) / 255f;
		float b = (argb & 255) / 255f;
		float x0 = -hx, y0 = -hy, z0 = -hz, x1 = hx, y1 = hy, z1 = hz;
		quad(vertices, entry, x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1, r,g,b,a, 0,-1,0, light);
		quad(vertices, entry, x0,y1,z0, x0,y1,z1, x1,y1,z1, x1,y1,z0, r,g,b,a, 0,1,0, light);
		quad(vertices, entry, x0,y0,z0, x0,y1,z0, x1,y1,z0, x1,y0,z0, r,g,b,a, 0,0,-1, light);
		quad(vertices, entry, x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1, r,g,b,a, 0,0,1, light);
		quad(vertices, entry, x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0, r,g,b,a, -1,0,0, light);
		quad(vertices, entry, x1,y0,z0, x1,y1,z0, x1,y1,z1, x1,y0,z1, r,g,b,a, 1,0,0, light);
	}

	private static void quad(VertexConsumer vertices, MatrixStack.Entry entry,
			float x0,float y0,float z0, float x1,float y1,float z1,
			float x2,float y2,float z2, float x3,float y3,float z3,
			float r,float g,float b,float a, float nx,float ny,float nz, int light) {
		var matrix = entry.getPositionMatrix();
		vertex(vertices,matrix,x0,y0,z0,r,g,b,a,0,0,nx,ny,nz,light);
		vertex(vertices,matrix,x1,y1,z1,r,g,b,a,1,0,nx,ny,nz,light);
		vertex(vertices,matrix,x2,y2,z2,r,g,b,a,1,1,nx,ny,nz,light);
		vertex(vertices,matrix,x3,y3,z3,r,g,b,a,0,1,nx,ny,nz,light);
		// Both winding orders keep the tiny parts visible under render pipelines with culling changes.
		vertex(vertices,matrix,x0,y0,z0,r,g,b,a,0,0,nx,ny,nz,light);
		vertex(vertices,matrix,x3,y3,z3,r,g,b,a,0,1,nx,ny,nz,light);
		vertex(vertices,matrix,x2,y2,z2,r,g,b,a,1,1,nx,ny,nz,light);
		vertex(vertices,matrix,x1,y1,z1,r,g,b,a,1,0,nx,ny,nz,light);
	}

	private static void vertex(VertexConsumer vertices, org.joml.Matrix4f matrix,
			float x,float y,float z, float r,float g,float b,float a, float u,float v,
			float nx,float ny,float nz, int light) {
		vertices.vertex(matrix,x,y,z).color(r,g,b,a).texture(u,v).overlay(0).light(light).normal(nx,ny,nz);
	}

	@Override
	public Identifier getTexture(RagdollEntity entity) {
		return entity.tripodHull()?TRIPOD:WHITE;
	}
}
