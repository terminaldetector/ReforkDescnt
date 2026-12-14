package com.terminaldetector.drmd.world.micro;
import com.terminaldetector.drmd.world.access.WorldAccess;

import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.engineer.HeavyDrillDrops;
import net.minecraft.block.*;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import java.util.*;

/** Strong handheld pulses only. No background excavation, entities, tickets or per-block ticking. */
public final class ThermalDrillCut {
    public static final int MAX_WRITES=128,MAX_READS=256,MAX_SCAN=4096,MAX_EMITTERS=32;
    private static final double CONTACT_INSET = .5;
    private static final long HELD_GAP_TICKS = 6;
    private static final double HELD_DIRECTION_COS = .99;
    private static final Map<ServerWorld,Budget> WORLDS=new WeakHashMap<>();
    private static final class Budget {
        long tick=Long.MIN_VALUE;int scan,reads,writes,cuts,refused;final LinkedHashMap<UUID,Cursor> emitters=new LinkedHashMap<>();
        void at(long now){if(tick!=now){tick=now;scan=reads=writes=cuts=refused=0;}emitters.values().removeIf(c->now-c.last>100);}
        boolean exhausted(){return scan>=MAX_SCAN||reads>=MAX_READS||writes>=MAX_WRITES;}
    }
    private static final class Cursor {
        final Vec3d a,b,axis;final int radius,minX,minY,minZ,nx,ny,nz,volume;int index,incomplete;long last;boolean cycleFinished,complete,retryDeferred,retryOnly;
        final BitSet heated = new BitSet();
        Cursor(Vec3d a,Vec3d b,Vec3d axis,int r,long now){
            this.a=a;this.b=b;this.axis=axis;radius=r;last=now;minX=MathHelper.floor(Math.min(a.x,b.x)-r-1);minY=MathHelper.floor(Math.min(a.y,b.y)-r-1);minZ=MathHelper.floor(Math.min(a.z,b.z)-r-1);
            nx=MathHelper.floor(Math.max(a.x,b.x)+r+1)-minX+1;ny=MathHelper.floor(Math.max(a.y,b.y)+r+1)-minY+1;nz=MathHelper.floor(Math.max(a.z,b.z)+r+1)-minZ+1;volume=nx*ny*nz;
        }
        boolean matches(Vec3d start,Vec3d end,int r){return radius==r&&a.squaredDistanceTo(start)<1e-12&&b.squaredDistanceTo(end)<1e-12;}
        boolean recent(long now){return now >= last && now - last <= HELD_GAP_TICKS;}
        boolean sameHeldFront(Vec3d start,Vec3d direction,int r){
            if(complete||retryOnly||cycleFinished&&incomplete==0||r!=radius||axis.dotProduct(direction)<HELD_DIRECTION_COS)return false;
            var shift=start.subtract(a);
            double advance = shift.dotProduct(axis);
            return shift.crossProduct(axis).lengthSquared()<radius*radius/16.0
                    && advance >= -CONTACT_INSET && advance<=a.distanceTo(b)+radius;
        }
        boolean beamStillOnRim(Vec3d eye, Vec3d end, Vec3d direction, int r) {
            double reached = a.subtract(eye).dotProduct(direction);
            return !complete && radius == r && axis.dotProduct(direction) >= HELD_DIRECTION_COS
                    && reached >= 0 && reached <= eye.distanceTo(end)
                    && a.squaredDistanceTo(eye.add(direction.multiply(reached))) < radius*radius/16.0;
        }
        BlockPos next(){int n=index;index=(index+1)%volume;cycleFinished=index==0;return new BlockPos(minX+n/(ny*nz),minY+(n/nz)%ny,minZ+n%nz);}
    }
    public record Stats(long tick,int scanned,int inspected,int writes,int geometryChanges,int refused,int emitters){}
    public record HeldPulse(int changes, Vec3d beamEnd, boolean materialContact){}
    private record Applied(int changes, boolean contactedRim){}
    public static Stats stats(ServerWorld world){var b=WORLDS.get(world);return b==null?new Stats(world.getTime(),0,0,0,0,0,0):new Stats(b.tick,b.scan,b.reads,b.writes,b.cuts,b.refused,b.emitters.size());}
    private ThermalDrillCut(){}

    public static void stop(ServerWorld world, LivingEntity user) {
        if (!world.getServer().isOnThread()) return;
        var budget = WORLDS.get(world);
        if (budget != null) budget.emitters.remove(user.getUuid());
    }

    public static HeldPulse pulseHeld(ServerWorld world, BlockHitResult hit, Vec3d eye, Vec3d direction,
                                     LivingEntity user, int radius, int length) {
        Vec3d end = hit.getPos();
        if (!canPulse(world, direction, user, radius, length)) return new HeldPulse(0, end, false);
        var target = hit.getBlockPos();
        if (hit.getType() == HitResult.Type.BLOCK && TunnelCarving.canBore(world, target, user)
                && BlockDamage.isDamageable(world, target, world.getBlockState(target))) {
            var start = end.add(direction.multiply(CONTACT_INSET));
            return new HeldPulse(pulse(world, start, direction, user, radius, length), end, true);
        }
        long now = world.getTime();
        var budget = WORLDS.get(world);
        var cursor = budget == null ? null : budget.emitters.get(user.getUuid());
        // The centre ray can clear the wall at the softening radius. While the beam still
        // intersects that cut, finish its heated rim without admitting any new material.
        if (hit.getType() == HitResult.Type.MISS && cursor != null && cursor.recent(now)
                && cursor.beamStillOnRim(eye, end, direction, radius)) {
            budget.at(now);
            var applied = apply(world, user, budget, cursor, now, true);
            if (applied.contactedRim() || !cursor.complete && budget.exhausted()) {
                cursor.last = now;
                if (applied.contactedRim())
                    return new HeldPulse(applied.changes(), cursor.a.subtract(cursor.axis.multiply(CONTACT_INSET)), true);
                return new HeldPulse(0, end, false);
            }
        }
        stop(world, user);
        return new HeldPulse(0, end, false);
    }

    public static int pulse(ServerWorld world,BlockPos origin,Vec3d direction,LivingEntity user,int radius,int length){
        return pulse(world, Vec3d.ofCenter(origin), direction, user, radius, length);
    }

    private static int pulse(ServerWorld world,Vec3d a,Vec3d direction,LivingEntity user,int radius,int length){
        if (!canPulse(world, direction, user, radius, length)) return 0;
        long now=world.getTime();
        var axis=direction.normalize();var b=a.add(axis.multiply(length-1));var budget=WORLDS.computeIfAbsent(world,w->new Budget());budget.at(now);
        var cursor=budget.emitters.get(user.getUuid());
        if(cursor==null||!cursor.recent(now)||!cursor.matches(a,b,radius)&&!cursor.sameHeldFront(a,axis,radius)){
            if(cursor==null&&budget.emitters.size()>=MAX_EMITTERS){budget.refused++;return 0;}
            cursor=new Cursor(a,b,axis,radius,now);if(cursor.volume>MAX_SCAN){budget.refused++;return 0;}budget.emitters.put(user.getUuid(),cursor);
        }
        cursor.last=now;
        return apply(world, user, budget, cursor, now, false).changes();
    }

    private static boolean canPulse(ServerWorld world, Vec3d direction, LivingEntity user, int radius, int length) {
        long now = world.getTime();
        return world.getServer().isOnThread() && user != null && user.getWorld() == world && user.isAlive()
                && !user.isRemoved() && Double.isFinite(direction.lengthSquared()) && direction.lengthSquared() >= 1e-12
                && radius >= 2 && radius <= 3 && length >= 1 && length <= 5 && now >= 1
                && now <= Long.MAX_VALUE - ThermalDrillCell.COOL_TICKS;
    }

    private static Applied apply(ServerWorld world, LivingEntity user, Budget budget, Cursor cursor, long now,
                                 boolean heatedRimOnly) {
        int changes=0,visited=0;
        boolean contactedRim = false;
        try(var drops=new HeavyDrillDrops(world,user,cursor.a)){
            while(visited++<cursor.volume&&!budget.exhausted()){
                if(cursor.complete)break;
                if (cursor.cycleFinished) {
                    cursor.cycleFinished = false;
                    if (cursor.incomplete == 0 && !cursor.retryDeferred) {
                        cursor.complete = true;
                        break;
                    }
                    cursor.retryOnly = cursor.incomplete == 0;
                    cursor.incomplete = 0;
                    cursor.retryDeferred = false;
                }
                int candidate = cursor.index;
                var pos=cursor.next();budget.scan++;
                if (heatedRimOnly && !cursor.heated.get(candidate)) continue;
                if(ThermalBore.distanceTo(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,cursor.a.x,cursor.a.y,cursor.a.z,cursor.b.x,cursor.b.y,cursor.b.z)>cursor.radius+Math.sqrt(3)*.5)continue;
                budget.reads++;if(!WorldEditSafety.mayChange(world,pos,user)){budget.refused++;cursor.retryDeferred=true;continue;}
                var state=WorldAccess.of(world).readIfLoaded(pos).orElse(null);
                if(state==null||state.isAir()||!state.getFluidState().isEmpty())continue;
                var entity=world.getBlockEntity(pos);if(entity!=null&&!(entity instanceof CarvedBlockEntity))continue;
                var carved=entity instanceof CarvedBlockEntity c?c:null;
                if(carved!=null&&carved.thermalReadOnly()){budget.refused++;cursor.retryDeferred=true;continue;}
                var source=carved!=null?carved.source():com.terminaldetector.drmd.world.geometry.OrganicMaterials.materialSource(state);
                float hardness=source.getHardness(world,pos);
                if(!Float.isFinite(hardness)||hardness<0||hardness>=50||source.isOf(Blocks.BEDROCK)||!BlockDamage.isDamageable(world,pos,state))continue;
                var desired=new ThermalBore(cursor.a.x-pos.getX(),cursor.a.y-pos.getY(),cursor.a.z-pos.getZ(),cursor.b.x-pos.getX(),cursor.b.y-pos.getY(),cursor.b.z-pos.getZ(),cursor.radius);
                var before=carved==null||carved.thermal()==null?ThermalDrillCell.cold(now):carved.thermal();
                if (heatedRimOnly) {
                    if (before.dose() == 0 || before.coolAt() <= now) continue;
                    contactedRim = true;
                }
                if(before.lastPulse()>now){budget.refused++;cursor.retryDeferred=true;continue;}
                var next=before.pulse(now,hardness,desired,CarvedBlock.materialProfile(source));
                if(next==before&&now>before.lastPulse()){budget.refused++;continue;}
                if(next.heat()<3||next.bores().stream().noneMatch(q->q.sameAxis(desired)&&q.radius()>=desired.radius()))cursor.incomplete++;
                if(next==before)continue;
                long mask=carved==null?MicroGrid.FULL:carved.mask(),after=next.mask(mask);
                boolean geometry=after!=mask||!before.bores().equals(next.bores());
                if(after==MicroGrid.EMPTY){
                    if(drops.breakBlock(pos)){budget.writes++;budget.cuts++;changes++;updates(world,pos);}
                    else {budget.refused++;cursor.retryDeferred=true;}
                    continue;
                }
                boolean wrapped=carved==null;
                if(wrapped){carved=CarvedBlock.replace(world,pos,state,after);if(carved==null)continue;}
                carved.setThermal(next,after);cursor.heated.set(candidate);budget.writes++;
                if(geometry){budget.cuts++;changes++;}
                if(geometry||wrapped)updates(world,pos);
            }
        }
        return new Applied(changes, contactedRim);
    }
    /** At most six already-known neighbours per actual geometry change; no invented fluid sources. */
    private static void updates(ServerWorld world,BlockPos pos){
        world.getChunkManager().getLightingProvider().checkBlock(pos);world.updateNeighbors(pos,world.getBlockState(pos).getBlock());
        for(var d:Direction.values()){
            var at=pos.offset(d);
            var state=WorldAccess.of(world).readIfLoaded(at).orElse(null);
            if(state==null)continue;
            var fluid=state.getFluidState();
            if(!fluid.isEmpty())world.scheduleFluidTick(at,fluid.getFluid(),fluid.getFluid().getTickRate(world));
        }
        com.terminaldetector.drmd.world.store.SurfaceIngest.onGroundChanged(world,pos);
    }
}
