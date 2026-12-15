package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.weapon.core.CombatContacts;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** One server-thread snapshot per local cell, never retaining an entity or chunk past a tick. */
final class AirMineTick {
    private static final ThreadLocal<AirMineTick> CURRENT = ThreadLocal.withInitial(AirMineTick::new);
    private WeakReference<ServerWorld> owner = new WeakReference<>(null);
    private int tick;
    private final Map<Cell,Group> cells = new HashMap<>();
    private final Map<Cell,List<WeakReference<Entity>>> contacts = new HashMap<>();
    private final Map<D6ChunkPos,Boolean> ready = new HashMap<>();
    private CubicAvailability.Backend backend;

    static AirMineTick of(ServerWorld world) {
        var result = CURRENT.get();
        int now = world.getServer().getTicks();
        if (result.owner.get()!=world || result.tick!=now) {
            result.cells.clear();
            result.contacts.clear();
            result.ready.clear();
            result.tick=now;
            result.owner=new WeakReference<>(world);
            result.backend=CubicAvailability.backend(world);
        }
        return result;
    }

    // Share the broad phase for all four player variants, without sharing owners or
    // exact distance checks. Keep moving pilots live even outside BCC's entity index.
    boolean hasContact(ServerWorld world, ProjectileEntity mine, LivingEntity shooter, double radius) {
        double limit=radius*radius;
        for (var player:world.getServer().getPlayerManager().getPlayerList()) {
            if (player.getWorld()==world && player.squaredDistanceTo(mine)<limit
                    && CombatContacts.accepts(player,shooter)) return true;
        }
        var cell=Cell.at(mine.getX(),mine.getY(),mine.getZ());
        var nearby=contacts.get(cell);
        if (nearby==null) {
            // All stock variants are <= 4.5. Include the movement margin and the
            // full supported range of custom snapshots (8) for neighbouring mines.
            var candidates=BodySpatialIndex.otherEntities(world,null,cell.bounds().expand(6),
                    e -> CombatContacts.accepts(e,null));
            nearby=new ArrayList<>(candidates.size());
            for (var candidate:candidates) nearby.add(new WeakReference<>(candidate));
            contacts.put(cell,nearby);
        }
        for (var ref:nearby) {
            var e=ref.get();
            if (e==null || e.getWorld()!=world || !CombatContacts.accepts(e,shooter)) continue;
            var point=e instanceof PhysicsTarget physics ? physics.physicsCentre() : e.getPos();
            if (point.squaredDistanceTo(mine.getPos())<limit) return true;
        }
        return false;
    }

    record Cell(int x,int y,int z) {
        static Cell at(double x,double y,double z) {
            return new Cell(MathHelper.floor(x)>>2,MathHelper.floor(y)>>2,MathHelper.floor(z)>>2);
        }

        boolean blipTick(long tick) {
            return Math.floorMod(tick+13L*x+7L*y+z,24L)==0;
        }

        Box bounds() {
            // Cover the whole four-block cell, trigger distance and same-tick motion.
            return new Box(x*4,y*4,z*4,x*4+4,y*4+4,z*4+4).expand(3);
        }
    }

    static final class Group {
        final Cell cell;
        final int[] mines, others;
        private boolean blipped, burst;
        boolean firstBurst() { boolean first=!burst; burst=true; return first; }
        Group(ServerWorld world,Cell cell) {
            this.cell=cell;
            var bounds=cell.bounds();
            var nearby=world.getOtherEntities(null,bounds,
                    entity->entity.isAlive() && (entity instanceof LivingEntity || entity.isPushable()));
            int count=0;
            for (var e:nearby) if(e instanceof AirMineEntity) count++;
            mines=new int[count];
            others=new int[nearby.size()-count];
            int m=0,n=0;
            for (Entity e:nearby) {
                if (e instanceof AirMineEntity) mines[m++]=e.getId();
                else others[n++]=e.getId();
            }
        }
        boolean firstBlip() {
            if (blipped) return false;
            blipped=true;
            return true;
        }
    }

    Group group(ServerWorld world,AirMineEntity mine) {
        var cell=Cell.at(mine.getX(),mine.getY(),mine.getZ());
        var group=cells.get(cell);
        if (group==null) {
            group=new Group(world,cell);
            cells.put(cell,group);
        }
        return group;
    }

    /** Only resident geometry may enter native travel. Do not ask BCC to generate a neighbour. */
    boolean canMove(ServerWorld world,Box sweep) {
        if (backend==CubicAvailability.Backend.STOCK) return true;
        if (backend!=CubicAvailability.Backend.NATIVE_CUBIC) return false;
        int x0=MathHelper.floor(sweep.minX-1)>>4, x1=MathHelper.floor(sweep.maxX+1)>>4;
        int y0=MathHelper.floor(sweep.minY-1)>>4, y1=MathHelper.floor(sweep.maxY+1)>>4;
        int z0=MathHelper.floor(sweep.minZ-1)>>4, z1=MathHelper.floor(sweep.maxZ+1)>>4;
        if ((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>216) return false;
        for (int x=x0;x<=x1;x++) for (int y=y0;y<=y1;y++) for (int z=z0;z<=z1;z++) {
            var key=new D6ChunkPos(x,y,z);
            var full=ready.get(key);
            if(full==null) {
                full=!CubicAvailability.withinHeight(world,key) || CubicAvailability.available(world,key);
                ready.put(key,full);
            }
            if (!full) return false;
        }
        return true;
    }
}
