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
    private int searchAfter,lightAfter,defendAfter,flareAfter;
    private boolean returning;
    private boolean waiting,trail,mirrorWatch;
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
    boolean guidingObjective(){return route!=null && route.objective();}
    boolean guidingCache(){return route!=null && route.cache();}
    public boolean holding(){return (dataTracker.get(MODE)&8)!=0;}
    public boolean upgraded(){return (dataTracker.get(MODE)&16)!=0;}

    void assign(ServerPlayerEntity player){
        pilot=new WeakReference<>(player);
        flag(16,SupporterService.equipped(player));
    }
    void stopRoute(){
        if(route!=null)route.cancel();
        route=null;
        waiting=trail=mirrorWatch=false;
        flag(4,false);
    }
    boolean order(ServerPlayerEntity player,int id){
        if(player!=pilot.get())return false;
        String response;
        switch(id){
            case 0,4 -> {returning=id==0 && (holding()||squaredDistanceTo(player)>9);stopRoute();flag(8,false);response="follow";}
            case 1 -> {flag(2,!lighting());response=lighting()?"lights_on":"lights_off";}
            case 2,8,9,10 -> {
                if(age<searchAfter)return false;
                searchAfter=age+40;
                stopRoute();
                var order=id==10?SupporterRoute.Order.MIRRORS:id==9?SupporterRoute.Order.CACHE:id==8?SupporterRoute.Order.OBJECTIVE:SupporterRoute.Order.EXIT;
                route=new SupporterRoute(player.getServerWorld(),getPos(),player,order);
                flag(4,true);flag(8,false);
                response=route.mirrors()?"mirrors":route.cache()?"cache":route.objective()?"goal":route.expedition()?"gate":"searching";
            }
            case 3 -> {stopRoute();anchor=getPos();flag(8,true);response="hold";}
            case 7 -> {
                if(age<flareAfter)return false;
                var eye=player.getEyePos();
                // getRotationVec(1) uses LivingEntity.headYaw, which can still
                // predate the player's latest look packet when an order arrives.
                var data=com.terminaldetector.drmd.DescentPlayerData.get(player);
                var aim=data.isEnabled()?data.shipForward(player)
                    :player.getRotationVector(player.getPitch(),player.getYaw());
                var end=WorldEditSafety.loadedEnd(getWorld(),eye,eye.add(aim.multiply(32)));
                if(end.squaredDistanceTo(eye)<1)return false;
                var hit=getWorld().raycast(new RaycastContext(eye,end,RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE,player));
                var target=hit.getPos();
                for(var hull:BodySpatialIndex.query(getWorld(),new Box(eye,target).expand(.01))){
                    var contact=hull.physicsProjectileRaycast(eye,target).orElse(null);
                    if(contact!=null && eye.squaredDistanceTo(contact.tracePoint())<eye.squaredDistanceTo(target))
                        target=contact.tracePoint();
                }
                if(!SupporterFlare.launch(player,getBoundingBox().getCenter(),target))return false;
                flareAfter=age+20;
                response="flare";
            }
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
    private static Vec3d look(ServerPlayerEntity owner){
        var data=com.terminaldetector.drmd.DescentPlayerData.get(owner);
        return data.isEnabled()?data.shipForward(owner):owner.getRotationVec(1);
    }

    // Signal once on a genuine return, never continuously while orbiting the player.
    private void signalReturn(ServerPlayerEntity owner){
        double distance=squaredDistanceTo(owner);
        if(distance>64){returning=true;return;}
        if(!returning || distance>16)return;
        returning=false;
        var origin=getBoundingBox().getCenter();
        var toward=owner.getEyePos().subtract(origin);
        if(age<flareAfter || toward.lengthSquared()<.25 || toward.normalize().dotProduct(look(owner))<=-.25)return;
        if(SupporterFlare.launch(owner,origin,origin.add(toward.normalize().multiply(9))))flareAfter=age+20;
    }

    private Vec3d guide(ServerPlayerEntity owner){
        if(route.expedition()&&!route.inside()){
            stopRoute();
            return null;
        }
        // Revalidate even while waiting for a distant pilot. Do not keep a dead route alive.
        if(route.cache() && !route.cachePresent()){
            SupporterService.report(owner,"cache_lost");
            stopRoute();
            return null;
        }
        double separation=squaredDistanceTo(owner);
        if(!route.expedition() && separation>25 && age%10==0){
            var marker=route.marker();
            if(marker!=null)owner.getServerWorld().spawnParticles(owner,ParticleTypes.SOUL_FIRE_FLAME,false,
                    marker.x,marker.y,marker.z,1,0,0,0,0);
        }
        if(separation>100){
            if(!waiting){
                route.pause();
                SupporterService.report(owner,"wait");
            }
            waiting=true;
            return null;
        }
        waiting=false;
        var next=route.next(getPos());
        if(age>=flareAfter){
            var door=route.doorTarget(getPos());
            if(door!=null && SupporterFlare.launchGuide(owner,getBoundingBox().getCenter(),door))flareAfter=age+20;
        }
        if(route.failed()||route.done()){
            boolean found=route.done()&&!route.failed();
            SupporterService.report(owner,route.expedition() ?
                    !found?"unavailable":route.mirrors()?"mirrors_arrived":route.cache()?"cache_arrived":route.returnGate()?"at_gate":"goal_arrived"
                    : !found?"no_exit":route.trailOnly()?"returned":"arrived");
            boolean watch=found && route.mirrors();
            stopRoute();
            mirrorWatch=watch;
            if(found){anchor=getPos();flag(8,true);}
            return null;
        }
        if(route.expedition()&&next!=null&&age%6==0){
            var point=getBoundingBox().getCenter();
            owner.getServerWorld().spawnParticles(owner,ParticleTypes.SOUL_FIRE_FLAME,false,
                    point.x,point.y,point.z,1,0,0,0,0);
        }
        if(route.trailOnly()&&!trail){SupporterService.report(owner,"trail");trail=true;}
        return next;
    }
    private void approach(Vec3d goal){
        Vec3d v=getVelocity().multiply(.58);
        if(goal!=null){
            var delta=goal.subtract(getPos());
            double speed=Math.min(guiding()?.29:.76,delta.length()*.38);
            if(delta.lengthSquared()>(guiding()?.0001:.006)){
                var wanted=delta.normalize().multiply(speed);
                v=getVelocity().lerp(wanted,.5);
                float heading=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
                setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(),heading,20));
                setBodyYaw(getYaw());setHeadYaw(getYaw());
            }
        }
        if(v.lengthSquared()>(guiding()?.000001:.0001)&&!clearAt(getPos().add(v))){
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
                ||SupporterService.active(owner)!=this||squaredDistanceTo(owner)>96*96){stopRoute();discard();return;}
            SupporterRoute.remember(owner);
            flag(16,SupporterService.equipped(owner));
            var hostile=defend(world,owner);
            Vec3d goal;
            if(route!=null)goal=guide(owner);
            else if(holding()){
                goal=anchor;
                if(mirrorWatch && age%8==0 && squaredDistanceTo(owner)<64
                        && owner.isHolding(com.terminaldetector.drmd.weapon.items.ModItems.SUBSPACE_CALIBRATOR)){
                    var target=com.terminaldetector.drmd.world.subspace.SubspaceSystem.mirrorHint(owner);
                    if(target!=null)world.spawnParticles(owner,ParticleTypes.END_ROD,false,
                            target.x,target.y,target.z,1,0,0,0,0);
                }
            }
            else if(hostile!=null)goal=hostile;
            else {
                signalReturn(owner);
                goal=owner.getEyePos().add(Vec3d.fromPolar(0,owner.getYaw()+70).multiply(1.7)).add(0,-.2,0);
            }
            approach(goal);
            if(lighting()&&age>=lightAfter&&squaredDistanceTo(owner)<25){
                lightAfter=age+24;
                SupporterLight.place(owner,getPos(),true);
            }
        }
        super.tick();
    }
}
