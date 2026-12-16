package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.physics.collision.BodyTopology;
import com.terminaldetector.drmd.physics.collision.UnsupportedStructure;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.physics.MaskIslands;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.block.*;
import net.minecraft.entity.Entity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import java.util.*;
import java.util.function.Predicate;

/** Small unsupported engineered fragments after a real destructive blast; trees keep their adapter. */
public final class BlastStructuralCollapse {
    public static final int MAX_COMPONENT=256,MAX_CUTS=128,MAX_READS=4096,MAX_BODIES=4,MAX_NEARBY=64;
    // Half of the per-tick read ceiling remains available for the complete support query.
    private static final int CAPTURE_SCAN=MAX_READS/2,RADIUS=16;
    private static final Set<Block> INERT=Set.of(Blocks.COBBLESTONE,Blocks.MOSSY_COBBLESTONE,Blocks.IRON_BLOCK,Blocks.GOLD_BLOCK,
        Blocks.DIAMOND_BLOCK,Blocks.OBSIDIAN,Blocks.GLASS,Blocks.BRICKS,Blocks.OXIDIZED_COPPER,
        Blocks.PRISMARINE_BRICKS,Blocks.DARK_PRISMARINE,Blocks.CYAN_STAINED_GLASS,Blocks.SEA_LANTERN,
        Blocks.MUD_BRICKS,Blocks.DEEPSLATE_BRICKS,Blocks.CRACKED_DEEPSLATE_BRICKS,Blocks.DEEPSLATE_TILES,
        Blocks.SANDSTONE,Blocks.CUT_SANDSTONE,Blocks.SMOOTH_SANDSTONE,Blocks.RED_SANDSTONE,
        Blocks.CUT_RED_SANDSTONE,Blocks.SMOOTH_RED_SANDSTONE);
    private static final Map<ServerWorld,Budget> BUDGETS=new WeakHashMap<>();
    private static final class Budget {
        final long tick;int reads,bodies;
        Budget(long tick){this.tick=tick;}
        boolean read(){if(reads>=MAX_READS)return false;reads++;return true;}
    }
    private BlastStructuralCollapse(){}
    private static Budget budget(ServerWorld world){
        var b=BUDGETS.get(world);if(b==null||b.tick!=world.getTime()){b=new Budget(world.getTime());BUDGETS.put(world,b);}return b;
    }
    private static boolean enabled(ServerWorld world){return world.getServer().isOnThread()&&PhysicsProfileState.expanded(world);}
    /** Track the moving load. A balanced piece stays an interactive BlockBody
     * indefinitely and used to reserve one slot for the rest of the save. A new
     * force or support loss immediately resets its supportedTicks to zero. */
    static boolean atCapacity(ServerWorld world, Box area) {
        int active = 0;
        for (var body : BodySpatialIndex.query(world,area.expand(32))) {
            if (body.physicsGravity() && body.supportedTicks() < 20 && ++active >= MAX_NEARBY)
                return true;
        }
        return false;
    }
    static boolean buildingMaterial(BlockState state){
        if(!StructuralMaterials.eligible(state))return false;
        if(INERT.contains(state.getBlock())||state.isIn(BlockTags.PLANKS)||StructuralMaterials.authoredPartial(state)
                ||StructuralMaterials.terrain(state))return true;
        // Keep old authored palettes readable. Automatic transfer additionally requires passive().
        if(state.isIn(BlockTags.DIRT)||state.isIn(BlockTags.SAND)||state.isIn(BlockTags.LOGS)
                ||state.isIn(BlockTags.LEAVES))return false;
        if((state.isIn(BlockTags.BASE_STONE_OVERWORLD)||state.isIn(BlockTags.BASE_STONE_NETHER))
                &&!StructuralMaterials.passive(state))return false;
        return state.isFullCube(net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN);
    }
    static boolean partialMaterial(BlockState state){
        return (StructuralMaterials.authoredPartial(state)||BodyLocalDoors.supports(state)||BodyLocalHatches.supports(state))
                &&StructuralMaterials.eligible(state);
    }
    static boolean naturalFoundation(BlockState state){
        return StructuralMaterials.ground(state)&&StructuralMaterials.eligible(state);
    }
    static boolean inert(BlockState state){
        if(!StructuralMaterials.eligible(state))return false;
        if(BodyLocalDoors.supports(state)||BodyLocalHatches.supports(state)||state.isOf(Blocks.LEVER))return true;
        var create=CreateAssembly.classify(state);
        if(create!=CreateAssembly.Kind.OTHER)return create==CreateAssembly.Kind.MATERIAL;
        // Require the same admission as BlockBodyEntity.supports before attempting a transfer.
        return StructuralMaterials.passive(state) && (state.isIn(BlockTags.LOGS)
                ||state.getBlock() instanceof com.terminaldetector.drmd.world.geometry.OrganicBlock
                ||state.getBlock() instanceof com.terminaldetector.drmd.world.geometry.RigidTerrainBlock
                ||buildingMaterial(state));
    }
    /** Material resistance is shared by direct cuts and the pressure that reaches blast cells. */
    public static boolean canBreak(ServerWorld world,BlockPos pos,BlockState state,double pressure){
        float hardness=state.getHardness(world,pos);
        return !state.isAir() && hardness>=0 && Double.isFinite(pressure)
            && pressure>=Math.max(12,Math.max(hardness*12,state.getBlock().getBlastResistance()*4));
    }
    public static void impact(ServerWorld world,BlockPos pos,Vec3d impact,float damage,Entity attacker){
        if(!enabled(world)||!WorldEditSafety.mayChange(world,pos,attacker))return;
        var state=WorldAccess.of(world).readIfLoaded(pos);
        // Log beams that belong to a building can fail the tree-specific cut.
        // They are still load-bearing material for the ordinary structural solver.
        if(state.isEmpty()||!inert(state.get())||!canBreak(world,pos,state.get(),damage))return;
        if(com.terminaldetector.drmd.world.micro.BlastFragments.cut(world,pos,attacker,impact))finish(world,List.of(pos),impact,damage/24,
            p->WorldEditSafety.mayChange(world,p,attacker));
    }
    /** Snapshot only the blast's own admitted inert material, before vanilla or microdamage edits it. */
    public static List<BlockPos> capture(ServerWorld world,List<BlockPos> affected){
        if(!enabled(world))return List.of();var b=budget(world);if(b.bodies>=MAX_BODIES)return List.of();
        var cuts=new LinkedHashSet<BlockPos>();var access=WorldAccess.of(world);
        for(int i=0;i<Math.min(CAPTURE_SCAN,affected.size())&&cuts.size()<MAX_CUTS;i++){
            if(!b.read())break;var p=affected.get(i);var state=access.readIfLoaded(p);
            if (state.isPresent() && (inert(state.get()) || state.get().getBlock() instanceof CarvedBlock
                    && Contacts.transferable(world, p))) cuts.add(p.toImmutable());
        }
        return List.copyOf(cuts);
    }
    /** No guessed cuts: formerly admitted material must now be empty or replaceable (e.g. blast fire). */
    public static int finish(ServerWorld world,List<BlockPos> cuts,Vec3d centre,float power){
        return finish(world,cuts,centre,power,p->com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,p,null));
    }
    public static int finish(ServerWorld world,List<BlockPos> cuts,Vec3d centre,float power,Predicate<BlockPos> mayDetach){
        if(!enabled(world)||cuts.isEmpty()||cuts.size()>MAX_CUTS||!Float.isFinite(power)||power<=0
            ||!Double.isFinite(centre.lengthSquared()))return 0;
        var b=budget(world);if(b.bodies>=MAX_BODIES)return 0;
        if(atCapacity(world,new Box(centre,centre)))return 0;
        Objects.requireNonNull(mayDetach);
        var read=new Reader(world,b,mayDetach);var considered=new HashSet<BodyTopology.Cell>();int created=0;
        for(var cut:cuts){
            var removed=read.state(cut);if(removed.isEmpty()||!empty(removed.get()))continue;
            for(var d:Direction.values()){
                if(b.bodies>=MAX_BODIES||b.reads>=MAX_READS)return created;
                var seed=cell(cut.offset(d));if(!considered.add(seed))continue;
                var probe=UnsupportedStructure.examine(seed,read::contact,read::touching,MAX_COMPONENT,RADIUS);considered.addAll(probe.cells());
                if(probe.status()!=UnsupportedStructure.Status.DETACHED)continue;
                var selected=new LinkedHashMap<BlockPos,BlockState>();
                for(var c:probe.cells()){var p=pos(c);selected.put(p,read.state(p).orElseThrow());}
                var fixtures=new HashSet<BlockPos>();
                for(var p:selected.keySet())for(var face:Direction.values()){
                    var at=p.offset(face);
                    var known=read.cache.get(at);
                    if(known!=null && known.filter(StructuralMaterials::fixture).isPresent())fixtures.add(at);
                }
                StructureCollapse.addCanopy(selected,read::state,mayDetach,fixtures);
                BlockBodyEntity body;
                try{body=BlockBodyEntity.assembleSelection(world,selected);}
                catch(RuntimeException failure){
                    // An assembler rejection may be contained only after its complete rollback is observed.
                    if(selected.entrySet().stream().allMatch(e->WorldAccess.of(world).readIfLoaded(e.getKey()).filter(e.getValue()::equals).isPresent()))continue;
                    throw failure;
                }
                b.bodies++;created++;body.setPhysicsGravity(true);
                StructureCollapse.releaseFixtures(world,fixtures,mayDetach);
                var direction=body.getBoundingBox().getCenter().subtract(centre);
                if(direction.lengthSquared()<1e-8)direction=new Vec3d(1,0,0);
                var point=selected.keySet().stream().min(Comparator.comparingDouble(p->p.toCenterPos().squaredDistanceTo(centre))).orElseThrow().toCenterPos();
                body.weaponImpulse(point,direction,(float)(Math.min(16,power)*24));
                // Cached pre-transfer cells cannot seed a second body in this same explosion.
                for(var p:selected.keySet())read.cache.put(p,Optional.of(Blocks.AIR.getDefaultState()));
            }
        }
        return created;
    }
    private static BodyTopology.Cell cell(BlockPos p){return new BodyTopology.Cell(p.getX(),p.getY(),p.getZ());}
    private static BlockPos pos(BodyTopology.Cell c){return new BlockPos(c.x(),c.y(),c.z());}
    static boolean empty(BlockState state){
        if(state.hasBlockEntity()||state.getBlock() instanceof BlockEntityProvider)return false;
        if(state.isAir()||state.getBlock() instanceof FluidBlock)return true;
        if(StructuralMaterials.wet(state)||StructuralMaterials.stemFamily(state)!=null)return false;
        // Replaceable technical cells are not air. Leave foliage to the tree adapter.
        return state.getBlock() instanceof LeavesBlock || state.getBlock() instanceof AbstractFireBlock
            ||StructuralMaterials.fixture(state) || state.isReplaceable() && state.getBlock() instanceof PlantBlock;
    }
    private static final class Reader {

        final ServerWorld world;final Budget budget;final Predicate<BlockPos> permission;final Map<BlockPos,Optional<BlockState>> cache=new HashMap<>();
        final Contacts contacts=new Contacts();
        Reader(ServerWorld world,Budget budget,Predicate<BlockPos> permission){this.world=world;this.budget=budget;this.permission=permission;}
        Optional<BlockState> state(BlockPos p){
            var known=cache.get(p);if(known!=null)return known;
            if(!budget.read())return Optional.empty();
            var value=world.getWorldBorder().contains(p)?WorldAccess.of(world).readIfLoaded(p):Optional.<BlockState>empty();
            if (value.isPresent() && !contacts.observe(world,p,value.get())) value=Optional.empty();
            cache.put(p.toImmutable(),value);return value;
        }
        UnsupportedStructure.Contact contact(BodyTopology.Cell cell){
            var state=state(pos(cell));
            if (contacts.parts(pos(cell)).length > 1) {
                SupportLossQueue.carved(world, pos(cell));
                return UnsupportedStructure.Contact.UNKNOWN;
            }
            return state.isEmpty()?UnsupportedStructure.Contact.UNKNOWN
                :empty(state.get())?UnsupportedStructure.Contact.EMPTY:contacts.movable(pos(cell),state.get())&&permission.test(pos(cell))?UnsupportedStructure.Contact.MATERIAL:UnsupportedStructure.Contact.ANCHOR;
        }
        boolean touching(BodyTopology.Cell from,BodyTopology.Cell to) {
            var first=state(pos(from)).orElseThrow();var second=state(pos(to)).orElseThrow();
            return contacts.touching(pos(from),first,pos(to),second);
        }
    }
    static final class Contacts {
        private static final List<Box> FULL=List.of(new Box(BlockPos.ORIGIN));
        private static final double CONTACT_EPSILON=1e-6;
        private final Map<BlockState,List<Box>> shapes=new HashMap<>();
        // The full-cell path shares one sentinel. Split a cut once per observation, not per seam.
        private static final CellSnapshot[] WHOLE = { null };
        private record Cut(CellSnapshot shape, BlockState material, CellSnapshot[] parts, boolean movable) {
            static Cut of(CellSnapshot shape, BlockState material, boolean movable) {
                // A fixed owner is one obstacle even if several disconnected
                // islands occupy it. Only a transferable cut needs a split.
                if (!movable) return new Cut(shape, material, new CellSnapshot[]{shape}, false);
                var masks = MaskIslands.components(shape.mask());
                var parts = new CellSnapshot[masks.length];
                for (int i = 0; i < masks.length; i++)
                    parts[i] = masks[i] == shape.mask() ? shape
                            : new CellSnapshot(masks[i], shape.revision(), shape.lastOperation());
                return new Cut(shape, material, parts, movable);
            }
        }
        private final Map<BlockPos,Cut> cuts = new HashMap<>();

        private static CarvedBlockEntity loaded(ServerWorld world, BlockPos pos) {
            var cube = D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ());
            var column = CubicAvailability.fullColumnAt(world, cube);
            if (column == null) return null;
            var be = column.getBlockEntity(pos, net.minecraft.world.chunk.WorldChunk.CreationType.CHECK);
            return be instanceof CarvedBlockEntity cell && !cell.isRemoved() ? cell : null;
        }

        static boolean transferable(ServerWorld world, BlockPos pos) {
            var cell = loaded(world, pos);
            return cell != null && BlockBodyEntity.supportsCarved(cell);
        }

        static boolean wetRigid(ServerWorld world, BlockPos pos) {
            var cell = loaded(world, pos);
            return rigidSupport(cell) && StructuralMaterials.wet(cell.getCachedState());
        }

        /** Water makes a rigid cut immovable, but does not fill any bearing
         * patch. Unknown and curved carriers have no trustworthy lattice here. */
        static boolean rigidSupport(CarvedBlockEntity cell) {
            return cell != null && cell.authoredRigid() && !cell.organic() && !cell.thermalReadOnly()
                    && cell.thermal() == null && CarvedBlock.rigidMaterial(cell.source())
                    && cell.mask() != 0 && cell.mask() != -1L;
        }

        /** Even an immovable natural carrier cannot prop up a wall through a
         * missing face. Use its occupancy only for contact. The owning block
         * entity, fluid, thermal data and smooth surface stay in the world. */
        private static boolean supportMask(CarvedBlockEntity cell) {
            return cell != null && !cell.thermalReadOnly() && cell.thermal() == null
                    && cell.mask() != 0 && cell.mask() != -1L;
        }

        static boolean supportMask(ServerWorld world, BlockPos pos) {
            return supportMask(loaded(world,pos));
        }

        /** A missing block entity is unknown even when the block palette is available.
         * Unsupported geometry remains a static anchor. Never retain a world or BE in a job. */
        boolean observe(ServerWorld world, BlockPos pos, BlockState state) {
            if (!(state.getBlock() instanceof CarvedBlock)) return true;
            var cell = loaded(world, pos);
            if (cell == null || cell.getCachedState() != state) return false;
            if (supportMask(cell))
                cuts.put(pos.toImmutable(), Cut.of(cell.geometry(), cell.source(), BlockBodyEntity.supportsCarved(cell)));
            return true;
        }

        CellSnapshot[] parts(BlockPos pos) {
            var cut = cuts.get(pos);
            return cut == null ? WHOLE : cut.parts;
        }

        long occupied(BlockPos pos) {
            var cut = cuts.get(pos);
            return cut == null ? -1L : cut.shape.mask();
        }

        BlockState material(BlockPos pos, BlockState state) {
            var cut = cuts.get(pos);
            return cut == null ? state : cut.material;
        }

        boolean movable(BlockPos pos, BlockState state) {
            if (!(state.getBlock() instanceof CarvedBlock)) return inert(state);
            var cut = cuts.get(pos);
            return cut != null && cut.movable();
        }

        boolean current(ServerWorld world) {
            for (var e : cuts.entrySet()) {
                var cell = loaded(world, e.getKey());
                var cut = e.getValue();
                if (!supportMask(cell) || cell.geometry() != cut.shape() || cell.source() != cut.material()
                        || BlockBodyEntity.supportsCarved(cell) != cut.movable()) return false;
            }
            return true;
        }

        boolean touching(BlockPos from, BlockState first, BlockPos to, BlockState second) {
            int dx = to.getX()-from.getX(), dy = to.getY()-from.getY(), dz = to.getZ()-from.getZ();
            var a = first.getBlock() instanceof CarvedBlock ? cuts.get(from) : null;
            var b = second.getBlock() instanceof CarvedBlock ? cuts.get(to) : null;
            return touching(a == null ? first : a.material, a == null ? null : a.shape,
                    b == null ? second : b.material, b == null ? null : b.shape, dx,dy,dz);
        }

        /** Same seam test in the moving body's local lattice. Each state describes
         * the actual material, independently of its optional quarter-cell damage. */
        boolean touching(BlockState first, CellSnapshot a, BlockState second, CellSnapshot b,
                         int dx, int dy, int dz) {
            if (a == null && b == null) return touching(first,second,dx,dy,dz);
            if (a == null) return cutAgainst(b, second, first, -dx, -dy, -dz);
            if (b == null) return cutAgainst(a, first, second, dx, dy, dz);
            return MasonryContact.bonded(a.mask(), b.mask(), dx, dy, dz,
                    CarvedBlock.materialProfile(first), first.getBlock() == second.getBlock());
        }

        private boolean cutAgainst(CellSnapshot cut, BlockState material, BlockState other, int dx, int dy, int dz) {
            int patches = MasonryContact.face(cut.mask(),dx,dy,dz);
            if (patches == 0) return false;
            boolean same = material.getBlock() == OrganicMaterials.materialSource(other).getBlock();
            var profile = CarvedBlock.materialProfile(material);
            if (!StructuralMaterials.shapedSupport(other)) return MasonryContact.holds(Integer.bitCount(patches)/16.0, 1, profile, same);
            double area = 0, footprint = 0;
            for (Box box : shape(other)) {
                // Only rectangles whose normal extent reaches the shared plane can carry load.
                if (dx > 0 && box.minX > CONTACT_EPSILON || dx < 0 && box.maxX < 1-CONTACT_EPSILON
                        || dy > 0 && box.minY > CONTACT_EPSILON || dy < 0 && box.maxY < 1-CONTACT_EPSILON
                        || dz > 0 && box.minZ > CONTACT_EPSILON || dz < 0 && box.maxZ < 1-CONTACT_EPSILON) continue;
                double u0 = dx != 0 ? box.minZ : box.minX, u1 = dx != 0 ? box.maxZ : box.maxX;
                double v0 = dy != 0 ? box.minZ : box.minY, v1 = dy != 0 ? box.maxZ : box.maxY;
                area += MasonryContact.clipped(patches, u0,v0,u1,v1);
                footprint += Math.max(0,Math.min(1,u1)-Math.max(0,u0)) * Math.max(0,Math.min(1,v1)-Math.max(0,v0));
            }
            return MasonryContact.holds(area, footprint, profile, same);
        }

        boolean touching(BlockState first,BlockState second,int dx,int dy,int dz) {
            if(!StructuralMaterials.shapedSupport(first)&&!StructuralMaterials.shapedSupport(second))return true;
            for(var a:shape(first))for(var b:shape(second)) {
                double x=overlap(a.minX,a.maxX,b.minX+dx,b.maxX+dx);
                double y=overlap(a.minY,a.maxY,b.minY+dy,b.maxY+dy);
                double z=overlap(a.minZ,a.maxZ,b.minZ+dz,b.maxZ+dz);
                if(x>=(dx==0?CONTACT_EPSILON:-CONTACT_EPSILON)
                    &&y>=(dy==0?CONTACT_EPSILON:-CONTACT_EPSILON)
                    &&z>=(dz==0?CONTACT_EPSILON:-CONTACT_EPSILON))return true;
            }
            return false;
        }
        private List<Box> shape(BlockState state) {
            return StructuralMaterials.shapedSupport(state)?shapes.computeIfAbsent(state,s->StructuralMaterials.shape(s).getBoundingBoxes()):FULL;
        }
        private static double overlap(double a0,double a1,double b0,double b1) {
            return Math.min(a1,b1)-Math.max(a0,b0);
        }
    }
}
