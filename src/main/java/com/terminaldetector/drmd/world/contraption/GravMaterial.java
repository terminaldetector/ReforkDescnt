package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraftforge.common.extensions.IForgeBlockState;
import net.minecraftforge.event.ForgeEventFactory;

import java.util.Map;
import java.util.WeakHashMap;

/** Autonomous material transfer. Never adopts a pre-existing body, never breaks
 * a block for loot and never constructs a second copy of a removed cell. */
public final class GravMaterial {
    private static final class Budget {
        long tick=Long.MIN_VALUE;
        int probes;
        long nextLift=Long.MIN_VALUE;
    }
    private static final WeakHashMap<ServerWorld,Budget> BUDGETS=new WeakHashMap<>();
    private static final Direction[] SIDES=Direction.values();
    private GravMaterial(){}

    public static boolean allowed(DroneEntity actor,ServerWorld world,BlockPos point){
        return actor.getWorld()==world&&actor.isAlive()&&!actor.isRemoved()
            &&WorldEditSafety.permitsNaturalDebris(world,point)
            &&WorldEditSafety.mayChange(world,point,actor);
    }
    /** Exposed ground only. A neighbouring structure, machine, fluid or actor
     * vetoes the lift even if the selected ground itself would be movable. */
    private static boolean exposed(ServerWorld world,BlockPos at,Direction side){
        if(!world.getBlockState(at.offset(side)).isAir())return false;
        for(var direction:SIDES){
            var state=world.getBlockState(at.offset(direction));
            if(!state.isAir()&&(!StructuralMaterials.terrain(state)||!StructuralMaterials.eligible(state)))return false;
        }
        return world.getEntitiesByClass(LivingEntity.class,new Box(at).expand(.15),LivingEntity::isAlive).isEmpty();
    }

    public static BlockBodyEntity take(DroneEntity actor,ServerWorld world,Vec3d direction,LivingEntity target){
        if(!world.getServer().isOnThread()||!allowed(actor,world,actor.getBlockPos()))return null;
        Budget budget;
        synchronized(BUDGETS){budget=BUDGETS.computeIfAbsent(world,w->new Budget());}
        long now=world.getTime();
        if(now!=budget.tick){budget.tick=now;budget.probes=0;}
        // No more than one new actor every four ticks even in a dense flock.
        if(now<budget.nextLift||budget.probes>=4)return null;
        budget.probes++;
        Vec3d start=actor.physicsCentre(),end=start.add(direction.multiply(8));
        if(!WorldEditSafety.loadedSegment(world,start,end))return null;
        var hit=world.raycast(new RaycastContext(start,end,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,actor));
        if(hit.getType()!=HitResult.Type.BLOCK||start.squaredDistanceTo(hit.getPos())<1.2)return null;
        var at=hit.getBlockPos().toImmutable();
        if(!allowed(actor,world,at)||!world.shouldTickEntity(at))return null;
        var state=world.getBlockState(at);
        if(!StructuralMaterials.terrain(state)||!StructuralMaterials.eligible(state)
                ||!BlastStructuralCollapse.inert(state)||!BlockBodyEntity.supports(state)
                ||world.getBlockEntity(at)!=null||!exposed(world,at,hit.getSide()))return null;
        if(!BodySpatialIndex.query(world,new Box(start,hit.getPos()).expand(.25)).isEmpty())return null;
        if(!ForgeEventFactory.getMobGriefingEvent(world,actor)
                ||!((IForgeBlockState)(Object)state).canEntityDestroy(world,at,actor)
                ||!ForgeEventFactory.onEntityDestroyBlock(actor,at,state))return null;
        // Revalidate after external protection callbacks and before entering the
        // same rollback-capable transfer used by falling constructions.
        if(!allowed(actor,world,at)||actor.getTarget()!=target||!target.isAlive()||target.getWorld()!=world
                ||!actor.canOperate()||!actor.physicsCentre().equals(start)
                ||world.getBlockState(at)!=state||!exposed(world,at,hit.getSide()))return null;
        budget.nextLift=now+4;
        try{
            var moved=BlockBodyEntity.assembleSelection(world,Map.of(at,state));
            moved.enablePhysicsGravity();
            if(FragmentCarry.held(moved.getUuid())||com.terminaldetector.drmd.physics.GravyPhysics.held(moved.getUuid()))return null;
            // Clear the surface along the actual exit face before lateral orbit.
            var outward=Vec3d.of(hit.getSide().getVector());
            moved.applyPhysicsImpulse(moved.physicsCentre(),outward.multiply(4.2*moved.physicsMass()));
            return moved;
        }catch(IllegalArgumentException refused){
            // Create glue, an unsupported palette or a refused entity spawn.
            return null;
        }catch(IllegalStateException changed){
            DescentMod.LOGGER.warn("Grav material transfer interrupted at {}",at,changed);
            return null;
        }
    }
}
