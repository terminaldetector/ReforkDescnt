package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

import java.util.function.BiPredicate;

/** Private calibrator trace. The panel traversal itself still belongs to PortalTravel. */
final class SubspaceNavigation {
    private SubspaceNavigation() {}

    record Leg(Vec3d next, double cost, boolean portal) {}

    /** A one-way aperture must be approached from its live face. Do not turn the
     * pilot around once they have started the last straight crossing. */
    static Vec3d approach(Vec3d start, Vec3d gate, int side) {
        double ahead=(start.z-gate.z)*side;
        return ahead>=0 && ahead<=4 && Math.abs(start.x-gate.x)<=1.5 && Math.abs(start.y-gate.y)<=1.5
                ? gate : gate.add(0,0,side*3);
    }

    /** Direct, mirror-pocket escape and the two outer aisles. Each proposed
     * segment is checked against the live cells, including player additions. */
    private static Leg path(Vec3d start,Vec3d end,Vec3d origin,BiPredicate<Vec3d,Vec3d> clear) {
        if (clear.test(start,end)) return new Leg(end,start.distanceTo(end),false);
        Vec3d mouth=origin.add(10,0,23);
        boolean viaMouth=start.squaredDistanceTo(mouth)>1 && clear.test(start,mouth);
        Leg best=viaMouth && clear.test(mouth,end)
                ? new Leg(mouth,start.distanceTo(mouth)+mouth.distanceTo(end),false) : null;
        for(int x:new int[]{4,16}) {
            Vec3d corner=origin.add(x,0,23);
            if(!clear.test(corner,end))continue;
            boolean direct=clear.test(start,corner);
            if(!direct && !(viaMouth && clear.test(mouth,corner)))continue;
            double distance=corner.distanceTo(end)+(direct?start.distanceTo(corner)
                    :start.distanceTo(mouth)+mouth.distanceTo(corner));
            if(best==null || distance<best.cost)best=new Leg(direct?corner:mouth,distance,false);
        }
        return best;
    }

    static Leg guide(Vec3d start, Vec3d end, Vec3d origin, Vec3d near, Vec3d far,
                     BiPredicate<Vec3d,Vec3d> clear) {
        Leg best=path(start,end,origin,clear);
        if(near==null || far==null)return best;
        for(int side=-1;side<=1;side+=2) {
            var front=side<0?near:far;
            var partner=side<0?far:near;
            var aim=approach(start,front,side);
            var exit=partner.add(0,0,-side*3);
            // Include the approach, departure and a two-block switching margin.
            double through=aim.distanceTo(front)+3+2;
            if(best!=null && start.distanceTo(aim)+through+exit.distanceTo(end)>=best.cost)continue;
            if(!clear.test(aim,front) || !clear.test(partner,exit))continue;
            var before=path(start,aim,origin,clear);
            if(before==null)continue;
            var after=path(exit,end,origin,clear);
            if(after==null)continue;
            double cost=before.cost+after.cost+through;
            if(best==null || cost<best.cost)best=new Leg(before.next,cost,true);
        }
        return best;
    }

    /** The native panel has a 5x5 opening but only its centre owns a block.
     * A line across its empty rim would lead through an unintended portal. */
    static boolean crosses(Vec3d a,Vec3d b,BlockPos gate) {
        if(gate==null || a.z==b.z)return false;
        double t=(gate.getZ()+.5-a.z)/(b.z-a.z);
        if(t<=0 || t>=1)return false;
        return Math.abs(a.x+(b.x-a.x)*t-gate.getX()-.5)<2.5
                && Math.abs(a.y+(b.y-a.y)*t-gate.getY()-.5)<2.5;
    }

    static void pulse(ServerPlayerEntity player,BlockPos origin,boolean returning) {
        var world=player.getServerWorld();
        var objective=SubspaceSystem.view(player);
        var access=WorldAccess.of(world);
        var start=player.getEyePos();
        var home=Vec3d.ofCenter(origin);
        boolean gate=returning || objective.objective()==5;
        var target=gate ? SubspaceSystem.guidedGate(player,false) : objective.target();
        if(target==null || !gate && objective.objective()==7 || access.readIfLoaded(target).isEmpty()) {
            player.sendMessage(Text.translatable("message.drmd.subspace.blocked"),true);
            return;
        }
        var goal=gate?approach(start,home,1):Vec3d.ofCenter(target);
        var shortcuts=SubspaceSystem.shortcut(world);
        var near=shortcuts.isEmpty()?null:shortcuts.getFirst();
        var far=shortcuts.isEmpty()?null:shortcuts.getLast();
        // DDA touches only loaded blocks. Apertures are endpoints, never a
        // transparent shortcut through the current space to the next goal.
        BiPredicate<Vec3d,Vec3d> clear=(a,b)->a.squaredDistanceTo(b)<=72*72
                && !crosses(a,b,near) && !crosses(a,b,far) && !crosses(a,b,origin) &&
                BlockView.raycast(a,b,access,(source,pos)->{
                    if(pos.equals(target) || pos.equals(near) || pos.equals(far))
                        return pos.equals(BlockPos.ofFloored(a)) || pos.equals(BlockPos.ofFloored(b)) ? null : Boolean.FALSE;
                    var state=source.readIfLoaded(pos).orElse(null);
                    return state!=null && state.isAir()?null:Boolean.FALSE;
                },source->Boolean.TRUE);
        Leg leg=guide(start,goal,home,near==null?null:Vec3d.ofCenter(near),
                far==null?null:Vec3d.ofCenter(far),clear);
        if(leg==null) {
            player.sendMessage(Text.translatable("message.drmd.subspace.blocked"),true);
            return;
        }
        var delta=leg.next.subtract(start);
        double length=delta.length();
        if(length<.1)return;
        for(int i=1;i<=9;i++){
            double distance=Math.min(length,i*1.15);
            var point=start.add(delta.multiply(distance/length));
            world.spawnParticles(player,leg.portal?ParticleTypes.WAX_ON:ParticleTypes.END_ROD,false,
                    point.x,point.y,point.z,1,0,0,0,0);
            if(distance==length)break;
        }
    }
}
