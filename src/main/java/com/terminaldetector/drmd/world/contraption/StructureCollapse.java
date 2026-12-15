package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.block.*;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Function;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;

/** Bounded support-cut adapter for a single trunk or freestanding one-block-wide column. */
public final class StructureCollapse {
    private static final int TREE_LIMIT=384;
    private static final int CANOPY_DISTANCE=6;
    private StructureCollapse() {}
    /** Use the blast's original cut candidates and read only loaded material. */
    public static void explosion(ServerWorld world,List<BlockPos> affected,Vec3d centre,float power,Predicate<BlockPos> allowed) {
        if(!Float.isFinite(power) || power<=0 || !com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world))return;
        var access=com.terminaldetector.drmd.world.access.WorldAccess.of(world);
        // Most craters contain no trees. Sort only real candidates, retaining
        // the lowest-root-first ordering without a distance vector per comparison.
        var ordered=new ArrayList<BlockPos>();
        for(int i=0, n=Math.min(affected.size(),2048);i<n;i++) {
            var pos=affected.get(i);
            var state=access.readIfLoaded(pos).orElse(null);
            if(state!=null && state.isIn(BlockTags.LOGS))ordered.add(pos);
        }
        if(ordered.isEmpty())return;
        ordered.sort(Comparator.comparingInt(BlockPos::getY)
                .thenComparingDouble(p->centre.squaredDistanceTo(p.getX()+.5,p.getY()+.5,p.getZ()+.5)));
        int bodies=0;
        for(var p:ordered) {
            if(bodies>=4)break;
            var state=access.readIfLoaded(p);
            if(state.isEmpty() || !state.orElseThrow().isIn(BlockTags.LOGS))continue;
            Vec3d direction=Vec3d.ofCenter(p).subtract(centre);
            if(direction.lengthSquared()<1e-6)direction=new Vec3d(1,0,0);
            if(rocketCut(world,p,direction,power*24,allowed)!=null)bodies++;
        }
    }
    public static BlockBodyEntity rocketCut(ServerWorld world,BlockPos root,Vec3d impact,Vec3d direction,float damage) {
        return rocketCut(world,root,direction,damage,
            p->com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,p,null));
    }

    public static BlockBodyEntity rocketCut(ServerWorld world,BlockPos root,Vec3d direction,float damage,Predicate<BlockPos> allowed) {
        if(!com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world)||!allowed.test(root))return null;
        var access=com.terminaldetector.drmd.world.access.WorldAccess.of(world);
        var rootState=access.readIfLoaded(root);if(rootState.isEmpty())return null;
        var base=rootState.orElseThrow();
        boolean tree=base.isIn(BlockTags.LOGS);
        if(!BlastStructuralCollapse.canBreak(world,root,base,damage)
            || !BlockBodyEntity.supports(base) || base.isIn(BlockTags.LEAVES) || world.getBlockEntity(root)!=null)return null;
        Map<BlockPos,BlockState> selected=new LinkedHashMap<>();
        var fixtures=new HashSet<BlockPos>();
        int top=root.getY();
        for(int y=1;y<=(tree?24:12);y++) {
            BlockPos p=root.up(y);var loaded=access.readIfLoaded(p);if(loaded.isEmpty())return null;
            var state=loaded.orElseThrow();
            if(tree?!state.isIn(BlockTags.LOGS):!state.isOf(base.getBlock()))break;
            if(!tree)for(Direction d:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST})
                if(access.readIfLoaded(p.offset(d)).filter(BlockState::isAir).isEmpty())return null;
            selected.put(p,state);top=p.getY();
        }
        var above=access.readIfLoaded(new BlockPos(root.getX(),top+1,root.getZ()));
        if(selected.isEmpty() || above.isEmpty() || (tree?above.orElseThrow().isIn(BlockTags.LOGS):!BlastStructuralCollapse.empty(above.orElseThrow())))return null;
        if(!tree && StructuralMaterials.fixture(above.orElseThrow()))fixtures.add(root.up(top-root.getY()+1));
        // Only real wood carries the trunk. Interlocking crowns must not join the
        // trunks of different generated trees into one immovable structure.
        if(tree) {
            var queue=new ArrayDeque<BlockPos>(selected.keySet());
            var visited=new HashSet<BlockPos>(selected.keySet());visited.add(root);
            while(!queue.isEmpty()) {
                var p=queue.removeFirst();
                for(var d:Direction.values()) {
                    var q=p.offset(d);
                    if(!visited.add(q))continue;
                    var loaded=access.readIfLoaded(q);if(loaded.isEmpty())return null;
                    var state=loaded.orElseThrow();
                    if(!state.isIn(BlockTags.LOGS)) {
                        // A village beam can share the exact log palette of a
                        // tree. Leave attached loads to the support graph.
                        if(!BlastStructuralCollapse.empty(state))return null;
                        if(StructuralMaterials.fixture(state))fixtures.add(q);
                        continue;
                    }
                    if(q.getY()<=root.getY())return null;
                    if(Math.abs(q.getX()-root.getX())>7 || Math.abs(q.getZ()-root.getZ())>7
                        || q.getY()>root.getY()+24 || selected.size()>=TREE_LIMIT)return null;
                    selected.put(q,state);queue.addLast(q);
                }
            }
            addCanopy(selected,access::readIfLoaded,allowed,fixtures);
        }
        if(selected.keySet().stream().anyMatch(p->!allowed.test(p)))return null;
        try {
            var body=BlockBodyEntity.assembleSelection(world,selected);
            if(!com.terminaldetector.drmd.world.micro.BlastFragments.cut(world,root,null,root.toCenterPos())){body.disassemble();return null;}
            body.setPhysicsGravity(true);
            releaseFixtures(world,fixtures,allowed);
            // Blast loads the lowest surviving section; offset force creates the tipping torque.
            Vec3d forcePoint=Vec3d.ofCenter(root.up());
            body.weaponImpulse(forcePoint,direction,damage);
            return body;
        } catch(IllegalArgumentException|IllegalStateException rejected) {return null;}
    }

    /** A perfectly centred cut used to let the whole tree land upright on its
     * stump. Bias the fall towards the overhang, with a stable direction for a
     * symmetric crown. Mixed timber buildings follow their normal load path. */
    static void tipFelledTree(BlockBodyEntity body, Map<BlockPos,BlockState> section) {
        BlockPos foot = null;
        int top = Integer.MIN_VALUE;
        for (var e : section.entrySet()) {
            if (e.getValue().isIn(BlockTags.LEAVES)) continue;
            if (!e.getValue().isIn(BlockTags.LOGS)) return;
            if (foot == null || e.getKey().getY() < foot.getY()) foot = e.getKey();
            top = Math.max(top, e.getKey().getY());
        }
        if (foot == null || top - foot.getY() < 2) return;
        var base = Vec3d.ofBottomCenter(foot);
        var offset = body.physicsCentre().subtract(base);
        var lean = new Vec3d(offset.x, 0, offset.z);
        if (lean.lengthSquared() < .01) {
            double angle = (Integer.rotateLeft(foot.hashCode() * 0x9e3779b9, 12) & 1023) * (Math.PI / 512);
            lean = new Vec3d(Math.cos(angle), 0, Math.sin(angle));
        }
        // Equal and opposite reactions: no free horizontal velocity on release.
        var impulse = lean.normalize().multiply(body.physicsMass() * .32);
        body.applyPhysicsImpulse(base, impulse.negate());
        body.applyPhysicsImpulse(body.physicsCentre(), impulse);
    }

    private record CanopyStep(BlockPos pos,int distance) {}

    /** Only logs seed the foliage flood, even in a mixed building. The small
     * trunk fast-path budget must not truncate an otherwise encodable crown. */
    static void addCanopy(Map<BlockPos,BlockState> selected,
                          Function<BlockPos,Optional<BlockState>> read, Predicate<BlockPos> allowed,
                          Set<BlockPos> fixtures) {
        if(selected.size()>=SupportLossQueue.INTACT_CELLS)return;
        var pending=new ArrayDeque<CanopyStep>();
        selected.forEach((pos,state)->{
            if(state.isIn(BlockTags.LOGS))pending.addLast(new CanopyStep(pos,0));
        });
        if(pending.isEmpty())return;
        var extent=new SupportSection(SupportLossQueue.INTACT_CELLS);
        for(var pos:selected.keySet())if(!extent.admit(pos,null))return;
        var seen=new HashSet<BlockPos>(selected.keySet());
        while(!pending.isEmpty()) {
            var source=pending.removeFirst();
            int distance=source.distance()+1;
            for(var direction:Direction.values()) {
                var leaf=source.pos().offset(direction);
                if(!seen.add(leaf))continue;
                var state=read.apply(leaf).orElse(null);
                if(state==null||state.isAir())continue;
                if(StructuralMaterials.fixture(state)){fixtures.add(leaf);continue;}
                if(distance>CANOPY_DISTANCE||!state.isIn(BlockTags.LEAVES)
                        ||state.hasBlockEntity()||StructuralMaterials.wet(state))continue;
                // A lower vanilla distance means that a different, standing log
                // supports this leaf more closely than the trunk being cut.
                if(state.contains(LeavesBlock.PERSISTENT)&&state.get(LeavesBlock.PERSISTENT)
                  ||state.contains(LeavesBlock.DISTANCE)&&state.get(LeavesBlock.DISTANCE)<distance)continue;
                if(!allowed.test(leaf))continue;
                if(!extent.admit(leaf,null))return;
                selected.put(leaf,state);
                pending.addLast(new CanopyStep(leaf,distance));
            }
        }
    }

    /** Assembly removes with FORCE_STATE to keep a rollback possible. Only
     * after it commits may unsupported vanilla attachments drop normally. */
    static void releaseFixtures(ServerWorld world,Set<BlockPos> fixtures,Predicate<BlockPos> allowed) {
        if(fixtures.isEmpty())return;
        var access=WorldAccess.of(world);
        for(var at:fixtures) {
            var state=access.readIfLoaded(at).orElse(null);
            if(state!=null && StructuralMaterials.fixture(state) && allowed.test(at)
                    && WorldEditSafety.mayChange(world,at,null) && !state.canPlaceAt(world,at))
                world.breakBlock(at,true);
        }
    }
}
