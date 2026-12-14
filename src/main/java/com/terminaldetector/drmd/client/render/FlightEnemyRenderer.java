package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.FlightEnemyEntity;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh;
import com.terminaldetector.drmd.entity.model.DroneModuleRig;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh.Panel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.render.entity.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;

/** Centre-based real hulls; no vanilla standing-model offset or camera-facing impostor. */
public final class FlightEnemyRenderer extends EntityRenderer<FlightEnemyEntity> {
    private static final Identifier WHITE=Identifier.ofVanilla("textures/misc/white.png");
    private static final Identifier PANELS=Identifier.of("drmd","textures/entity/flight_panels.png");
    private final FlightEnemyKind kind;
    public FlightEnemyRenderer(EntityRendererFactory.Context context,FlightEnemyKind kind){super(context);this.kind=kind;shadowRadius=kind.diameter*.35f;}
    @Override public void render(FlightEnemyEntity entity,float yaw,float delta,MatrixStack matrices,VertexConsumerProvider consumers,int light) {
        if(entity.isInvisible()){super.render(entity,yaw,delta,matrices,consumers,light);return;}
        float heading=MathHelper.lerpAngleDegrees(delta,entity.prevYaw,entity.getYaw()),pitch=MathHelper.lerp(delta,entity.prevPitch,entity.getPitch());
        float bank=entity.displayedFlightRoll(delta);
        var q=FlightEnemyPose.rotation(heading,pitch,bank);
        matrices.push();matrices.translate(0,entity.getHeight()*.5,0);matrices.multiply(q);float bodyScale=entity.getScale();matrices.scale(bodyScale,bodyScale,bodyScale);
        boolean detail = com.terminaldetector.drmd.ai.DroneFlightDetail.showSmallHullDetails(dispatcher.getSquaredDistanceToCamera(entity));
        boolean plated=detail&&getTexture(entity)==PANELS;
        var vertices=consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(plated?PANELS:WHITE));
        var entry=matrices.peek();
        double cameraX=Double.NaN,cameraY=Double.NaN,cameraZ=Double.NaN;
        var client=MinecraftClient.getInstance();
        if(!detail&&client.currentScreen==null&&Float.isFinite(bodyScale)&&bodyScale>0){
            // The active Camera is borrowed/restored by actual mirror/portal views too.
            // Subtract double world positions before the float quaternion transform.
            var camera=client.gameRenderer.getCamera().getPos();
            double x=(camera.x-MathHelper.lerp(delta,entity.prevX,entity.getX()))/bodyScale;
            double y=(camera.y-MathHelper.lerp(delta,entity.prevY,entity.getY())-entity.getHeight()*.5)/bodyScale;
            double z=(camera.z-MathHelper.lerp(delta,entity.prevZ,entity.getZ()))/bodyScale;
            var local=q.transformInverse(new org.joml.Vector3f((float)x,(float)y,(float)z));
            cameraX=local.x;cameraY=local.y;cameraZ=local.z;
        }
        // Cosmetic articulation in the shared physical frame. The JET leaves, ROCKET doors
        // and ORB dial move. Camera LOD never changes the drone's flight state.
        boolean powered=plated&&entity.isAlive()&&!entity.isAiDisabled();
        var role=plated?entity.getRole():null;
        boolean chipped=plated&&(entity.getHealth()<entity.getMaxHealth()*.7f
            ||role.armor>0&&entity.getDroneArmor()<=0);
        float angle=0,thrust=0;
        if(powered) {
            double dx=entity.getX()-entity.prevX,dy=entity.getY()-entity.prevY,dz=entity.getZ()-entity.prevZ;
            thrust=(float)Math.min(1,Math.sqrt(dx*dx+dy*dy+dz*dz)*2);
            if(kind==FlightEnemyKind.JET)angle=FlightEnemyMesh.jetFlex(bank);
            else angle=.58f*MathHelper.sin((entity.age+delta)*.083f+entity.getId());
        }
        float sin=angle==0?0:MathHelper.sin(angle),cos=angle==0?1:MathHelper.cos(angle);
        int wear=entity.moduleState();
        float pulse=powered?entity.workPulse(delta):0;
        var faces=FlightEnemyMesh.faces(kind,detail);
        for(int index=0;index<faces.size();index++){
            var face=faces.get(index);
            if(!FlightEnemyMesh.emitFace(kind,face,detail,cameraX,cameraY,cameraZ))continue;
            var panel=face.panel();
            boolean wing=plated&&kind==FlightEnemyKind.JET&&index<8;
            boolean shutter=kind==FlightEnemyKind.ROCKET&&face.closedHull()&&(panel==Panel.LEFT||panel==Panel.RIGHT);
            int module=wing?(index<4?DroneModuleRig.PORT:DroneModuleRig.STARBOARD)
                :panel==Panel.LEFT?DroneModuleRig.PORT:panel==Panel.RIGHT?DroneModuleRig.STARBOARD
                :panel==Panel.MANEUVER&&kind==FlightEnemyKind.ORB?
                    (face.vertices().getFirst().x()<0?DroneModuleRig.PORT:DroneModuleRig.STARBOARD)
                :panel==Panel.DRIVE?DroneModuleRig.DRIVE:panel==Panel.EYE||panel==Panel.OPTIC?DroneModuleRig.OPTICS:0;
            boolean failed=DroneModuleRig.disabled(wear,module);
            boolean rotates=!failed&&angle!=0&&(wing||panel==Panel.EYE);
            float pivot=wing?(index<4?-FlightEnemyMesh.JET_HINGE:FlightEnemyMesh.JET_HINGE):0;
            int rgb=face.rgb();
            if(plated){
                if(face.emissive()){
                    if(!powered||failed)rgb=0x32383b;
                    else if(panel==Panel.DRIVE)rgb=ColorHelper.Argb.lerp(thrust,0x443028,rgb);
                    else if(role==com.terminaldetector.drmd.ai.AiRole.SUPPORT)
                        rgb=ColorHelper.Argb.lerp(pulse,entity.loadedClamps()==0?0xffad2c:0x6af798,0xecfff9);
                    else if(role.shield>0&&entity.getDroneShield()<=0)rgb=0xff592b;
                }else if(entity.hurtTime>0)rgb=ColorHelper.Argb.lerp(Math.min(1,entity.hurtTime*.08f),rgb,0xff784d);
            }
            if(failed&&!face.emissive())rgb=ColorHelper.Argb.lerp(.54f,rgb,0x39261c);
            int illumination=face.emissive()&&!failed&&(!plated||powered)?LightmapTextureManager.MAX_LIGHT_COORDINATE:light;
            var n=face.normal();
            float nx=rotates?n.x()*cos-n.y()*sin:n.x(),ny=rotates?n.y()*cos+n.x()*sin:n.y();
            for(int i=0;i<4;i++){
                int corner=Math.min(i,face.vertices().size()-1);
                var p=face.vertices().get(corner);
                float x=p.x(),y=p.y();
                if(shutter&&!failed)y*=1-.91f*pulse;
                if(rotates){
                    x=pivot+(p.x()-pivot)*cos-p.y()*sin;
                    y=(p.x()-pivot)*sin+p.y()*cos;
                }
                vertices.vertex(entry,x,y,p.z()).color(0xff000000|rgb)
                    .texture(plated?panel.u(corner,chipped||DroneModuleRig.wear(wear,module)>0):0,plated?panel.v(corner):0)
                    .overlay(OverlayTexture.DEFAULT_UV).light(illumination).normal(entry,nx,ny,n.z());
            }
        }
        matrices.pop();
        if(entity instanceof com.terminaldetector.drmd.entity.TeleportFlyerEntity flyer
            &&(flyer.displayedPhase()==com.terminaldetector.drmd.ai.TeleportAbilityState.Phase.WARN
                ||flyer.displayedPhase()==com.terminaldetector.drmd.ai.TeleportAbilityState.Phase.COMMIT_PENDING)){
            // Marker is absolute int+fraction tracked data, independent of camera or body interpolation.
            var target=flyer.displayedDestination().add(0,flyer.getHeight()*.5,0);
            var interpolated=new Vec3d(MathHelper.lerp(delta,entity.prevX,entity.getX()),MathHelper.lerp(delta,entity.prevY,entity.getY()),MathHelper.lerp(delta,entity.prevZ,entity.getZ()));
            matrices.push();matrices.translate(target.x-interpolated.x,target.y-interpolated.y,target.z-interpolated.z);
            var line=consumers.getBuffer(RenderLayer.getLines());var marker=matrices.peek();float r=.55f;int color=0xffcbbdff;
            for(int plane=0;plane<3;plane++)for(int edge=0;edge<4;edge++){
                float a=edge<2?-r:r,b=edge==0||edge==3?-r:r;int next=(edge+1)%4;
                float c=next<2?-r:r,d=next==0||next==3?-r:r;
                if(plane==0)markerLine(line,marker,a,0,b,c,0,d,color);
                else if(plane==1)markerLine(line,marker,a,b,0,c,d,0,color);
                else markerLine(line,marker,0,a,b,0,c,d,color);
            }
            matrices.pop();
        }
        super.render(entity,yaw,delta,matrices,consumers,light);
    }
    private static void markerLine(VertexConsumer out,MatrixStack.Entry entry,float ax,float ay,float az,float bx,float by,float bz,int color){
        var direction=new Vec3d(bx-ax,by-ay,bz-az).normalize();
        out.vertex(entry,ax,ay,az).color(color).normal(entry,(float)direction.x,(float)direction.y,(float)direction.z);
        out.vertex(entry,bx,by,bz).color(color).normal(entry,(float)direction.x,(float)direction.y,(float)direction.z);
    }
    @Override public Identifier getTexture(FlightEnemyEntity entity){
        return kind!=FlightEnemyKind.TELEPORT_FLYER?PANELS:WHITE;
    }
}
