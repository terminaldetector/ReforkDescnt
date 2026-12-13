package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.*;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import java.lang.ref.WeakReference;

/** Friendly guide. Does not inherit the hostile squad's goals or use player input as a destination. */
public final class SupporterEntity extends PathAwareEntity {
    private static final TrackedData<Integer> MODE=DataTracker.registerData(SupporterEntity.class,TrackedDataHandlerRegistry.INTEGER);
    private WeakReference<ServerPlayerEntity> pilot=new WeakReference<>(null);
    private SupporterRoute route;
    private Vec3d anchor;
    private int searchAfter,lightAfter,defendAfter;
    private boolean waiting,trail;
    private HostileEntity threat;

    public SupporterEntity(EntityType<? extends SupporterEntity> type,World world){
        super(type,world);
        setNoGravity(true);
        setPersistent();
    }
    public static DefaultAttributeContainer.Builder attributes(){
        return createMobAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH,28)
            .add(EntityAttributes.GENERIC_FOLLOW_RANGE,24).add(EntityAttributes.GENERIC_MOVEMENT_SPEED,.32);
    }
    @Override protected void initDataTracker(DataTracker.Builder b){super.initDataTracker(b);b.add(MODE,0);}
    private void flag(int mask,boolean on){
        int n=dataTracker.get(MODE);
        dataTracker.set(MODE,on?n|mask:n&~mask);
    }
    public boolean lighting(){return (dataTracker.get(MODE)&2)!=0;}
    public boolean guiding(){return (dataTracker.get(MODE)&4)!=0;}
    public boolean holding(){return (dataTracker.get(MODE)&8)!=0;}
    public boolean upgraded(){return (dataTracker.get(MODE)&16)!=0;}

    void assign(ServerPlayerEntity player){
        pilot=new WeakReference<>(player);
        flag(16,SupporterService.equipped(player));
    }
    private void stopRoute(){
        route=null;
        waiting=trail=false;
        flag(4,false);
    }
    boolean order(ServerPlayerEntity player,int id){
        if(player!=pilot.get())return false;
        String response;
        switch(id){
            case 0,4 -> {stopRoute();flag(8,false);response="follow";}
            case 1 -> {flag(2,!lighting());response=lighting()?"lights_on":"lights_off";}
            case 2 -> {
                if(age<searchAfter)return false;
                searchAfter=age+40;
                stopRoute();
                route=new SupporterRoute(player.getServerWorld(),getPos(),player);
                flag(4,true);flag(8,false);response="searching";
            }
            case 3 -> {stopRoute();anchor=getPos();flag(8,true);response="hold";}
            case 6 -> {
                if(age<lightAfter)return false;
                lightAfter=age+8;
                response=SupporterLight.place(player,getPos(),false)?"placed":"no_torch";
            }
            default -> {return false;}
        }
        SupporterService.report(player,response);
        return true;
    }

    boolean clearAt(Vec3d at){
        var box=getDimensions(getPose()).getBoxAt(at);
        var world=getWorld();
        if(!world.getWorldBorder().contains(box)||box.minY<world.getBottomY()||box.maxY>=world.getTopY()
            ||!WorldEditSafety.loadedSegment(world,box.getMinPos(),box.getMaxPos())||!world.isSpaceEmpty(this,box))return false;
        var centre=box.getCenter();
        var hull=new OrientedBox(new Vec3(centre.x,centre.y,centre.z),new Vec3(getWidth()/2,getHeight()/2,getWidth()/2),Quat.IDENTITY);
        for(var body:BodySpatialIndex.query(world,box))if(body.collisionQuery().hasContact(hull,0))return false;
        return true;
    }
    boolean clearLine(Vec3d from,Vec3d to){
        var world=getWorld();
        if(!WorldEditSafety.loadedSegment(world,from,to)||world.raycast(new RaycastContext(from,to,
            RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,this)).getType()!=HitResult.Type.MISS)return false;
        for(var hull:BodySpatialIndex.query(world,new Box(from,to).expand(.01)))
            if(hull.physicsRaycast(from,to).isPresent())return false;
        return true;
    }
    private boolean imminent(HostileEntity mob,ServerPlayerEntity owner){
        return mob!=null&&mob.isAlive()&&mob.getWorld()==getWorld()&&!owner.isTeammate(mob)
            &&mob.squaredDistanceTo(owner)<144&&(mob.getTarget()==owner||mob.getTarget()==this
            ||mob==owner.getAttacker()||mob==owner.getAttacking());
    }
    private Vec3d defend(ServerWorld world,ServerPlayerEntity owner){
        if(!upgraded()){threat=null;return null;}
        if(!imminent(threat,owner)){
            threat=null;
            if(age%8!=0)return null;
            double nearest=144;
            for(var mob:world.getEntitiesByClass(HostileEntity.class,owner.getBoundingBox().expand(12),e->imminent(e,owner))){
                double d=mob.squaredDistanceTo(owner);
                if(d<nearest&&clearLine(getEyePos(),mob.getBoundingBox().getCenter())){threat=mob;nearest=d;}
            }
        }
        if(threat==null)return null;
        var point=threat.getBoundingBox().getCenter();
        if(!clearLine(getEyePos(),point)){threat=null;return null;}
        if(getEyePos().squaredDistanceTo(point)<6.25&&age>=defendAfter){
            defendAfter=age+18;
            if(threat.damage(getDamageSources().mobAttack(this),4)){
                world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,point.x,point.y,point.z,4,.1,.1,.1,.02);
            }
        }
        return point;
    }
    private Vec3d guide(ServerPlayerEntity owner){
        if(squaredDistanceTo(owner)>100){
            if(!waiting)SupporterService.report(owner,"wait");
            waiting=true;
            return null;
        }
        waiting=false;
        var next=route.next(getPos());
        if(route.failed()||route.done()){
            boolean found=route.done()&&!route.failed();
            SupporterService.report(owner,!found?"no_exit":route.trailOnly()?"returned":"arrived");
            stopRoute();
            if(found){anchor=getPos();flag(8,true);}
            return null;
        }
        if(route.trailOnly()&&!trail){SupporterService.report(owner,"trail");trail=true;}
        return next;
    }
    private void approach(Vec3d goal){
        Vec3d v=getVelocity().multiply(.58);
        if(goal!=null){
            var delta=goal.subtract(getPos());
            double speed=Math.min(guiding()?.29:.76,delta.length()*.38);
            if(delta.lengthSquared()>.006){
                var wanted=delta.normalize().multiply(speed);
                v=getVelocity().lerp(wanted,.5);
                float heading=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
                setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(),heading,20));
                setBodyYaw(getYaw());setHeadYaw(getYaw());
            }
        }
        if(v.lengthSquared()>.0001&&!clearAt(getPos().add(v))){
            Vec3d slide=new Vec3d(v.x,0,v.z);
            if(slide.lengthSquared()>.001&&clearAt(getPos().add(slide)))v=slide;
            else if(!guiding()&&clearAt(getPos().add(0,.18,0)))v=new Vec3d(0,.18,0);
            else v=Vec3d.ZERO;
        }
        setVelocity(v);
    }

    @Override public void tick(){
        if(getWorld() instanceof ServerWorld world){
            var owner=pilot.get();
            if(owner==null||owner.isRemoved()||!owner.isAlive()||owner.isSpectator()
                ||SupporterService.active(owner)!=this||squaredDistanceTo(owner)>96*96){discard();return;}
            SupporterRoute.remember(owner);
            flag(16,SupporterService.equipped(owner));
            var hostile=defend(world,owner);
            Vec3d goal;
            if(route!=null)goal=guide(owner);
            else if(holding())goal=anchor;
            else if(hostile!=null)goal=hostile;
            else goal=owner.getEyePos().add(Vec3d.fromPolar(0,owner.getYaw()+70).multiply(1.7)).add(0,-.2,0);
            approach(goal);
            if(lighting()&&age>=lightAfter&&squaredDistanceTo(owner)<25){
                lightAfter=age+24;
                SupporterLight.place(owner,getPos(),true);
            }
        }
        super.tick();
    }
}
