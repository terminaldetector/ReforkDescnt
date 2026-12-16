package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.*;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.reactor.BodyReactors;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorPartBlock;
import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.physics.collision.*;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.atmosphere.BlockBodyAirDrag;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.atmosphere.OrbitalHull;
import com.terminaldetector.drmd.world.atmosphere.OrbitalReentryThermal;
import com.terminaldetector.drmd.world.cubic.CubicBlockCodec;
import com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.geometry.RigidTerrainBlock;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.contraption.boarding.BodyGravityField;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.*;
import net.minecraft.entity.data.*;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.World;
import net.minecraft.registry.tag.BlockTags;
import java.util.*;

/** Inert local block grid. Physics position is COM; Entity tracks a fixed grid pivot across mass edits. */
public class BlockBodyEntity extends Entity implements PhysicsTarget {
    /** The material stays in the ordinary palette. Only displaced partial cells need a snapshot. */
    public record Cell(BlockPos pos, BlockState state, CellSnapshot cut) {
        public Cell(BlockPos pos, BlockState state) { this(pos,state,null); }
        public Cell {
            pos = pos.toImmutable();
            if (cut != null && (!CarvedBlock.rigidMaterial(state) || cut.mask()==0 || cut.mask()==MicroGrid.FULL))
                throw new IllegalArgumentException("Invalid displaced masonry cell");
        }
    }
    public static boolean supportsCarved(CarvedBlockEntity carved) {
        return carved != null && carved.transferableRigid();
    }

    private final Map<BlockPos,CellSnapshot> cuts = new HashMap<>();
    private final Map<BlockPos,List<BodyBounds>> cutParts = new HashMap<>();
    // Shared by the section BVH, local ray ownership and terrain support queries.
    // An empty list is an actual aperture (e.g. an open fence gate).
    private final Map<BlockPos,List<BodyBounds>> multipart = new HashMap<>();
    List<BodyBounds> localParts(BlockPos pos) {
        var cut = cutParts.get(pos);
        return cut != null ? cut : multipart.get(pos);
    }
    public CellSnapshot localCut(BlockPos pos) { return cuts.get(pos); }
    private HybridTerrain.Data cutGeometry(BlockPos pos) {
        var cut=localCut(pos);
        return cut==null ? null : new HybridTerrain.Data(getLocalBlock(pos),cut.mask(),false,
                List.of(),0,cut.revision(),true);
    }
    private static java.util.function.BiConsumer<BlockBodyEntity,Vec3> clientShapeListener=(b,p)->{};
    public static void clientShapeListener(java.util.function.BiConsumer<BlockBodyEntity,Vec3> listener){clientShapeListener=java.util.Objects.requireNonNull(listener);}
    public static final int MAX_BLOCKS=32768,MAX_ASSEMBLY_EDGE=128;
    public static final int MIN_LOCAL=-32,MAX_LOCAL=128;
    public static final int PATCH_LIMIT=256;
    private static final Vec3 WORLD_DOWN = new Vec3(0, -1, 0);
    private static final Vec3 NO_GRAVITY = new Vec3(0, 0, 0);
    private static final double GRAVITY_ACCELERATION = 9.81;
    /** Refuse an atomic damage batch before mutation if it would flood the world with entities. */
    public static final int MAX_NEW_FRAGMENTS_PER_EDIT=256;
    public static boolean validLocal(BlockPos p){return p.getX()>=MIN_LOCAL&&p.getY()>=MIN_LOCAL&&p.getZ()>=MIN_LOCAL&&p.getX()<MAX_LOCAL&&p.getY()<MAX_LOCAL&&p.getZ()<MAX_LOCAL;}
    private static final TrackedData<NbtCompound> SHAPE = DataTracker.registerData(BlockBodyEntity.class, TrackedDataHandlerRegistry.NBT_COMPOUND);
    private static final TrackedData<NbtCompound> PATCHES = DataTracker.registerData(BlockBodyEntity.class, TrackedDataHandlerRegistry.NBT_COMPOUND);
    private long baseRevision;
    private NbtList shapePatches=new NbtList();
    private static final TrackedData<NbtCompound> POSE = DataTracker.registerData(BlockBodyEntity.class, TrackedDataHandlerRegistry.NBT_COMPOUND);
    private static final Set<Block> SUPPORTED = Set.of(Blocks.STONE, Blocks.TUFF, Blocks.BASALT, Blocks.COBBLESTONE, Blocks.IRON_BLOCK,
        Blocks.GOLD_BLOCK, Blocks.DIAMOND_BLOCK, Blocks.OBSIDIAN, Blocks.GLASS, Blocks.BRICKS, Blocks.STONE_BRICKS,
        Blocks.OXIDIZED_COPPER,Blocks.PRISMARINE_BRICKS,Blocks.DARK_PRISMARINE,Blocks.CYAN_STAINED_GLASS,Blocks.SEA_LANTERN);
    private static final double MAX_LINEAR_SPEED = BodyStepBudget.MAX_LINEAR_SPEED;
    private static final double MAX_ANGULAR_SPEED = 2;
    private D6Volume<BlockState> volume = new D6Volume<>(Blocks.AIR.getDefaultState());
    /** Shape reads are restricted to the body grid and never sample live world terrain. */
    private final BlockView localTerrain = new HybridTerrain.LocalCuts() {
        @Override public HybridTerrain.Data cutAt(BlockPos pos) { return cutGeometry(pos); }
        @Override public BlockState getBlockState(BlockPos pos) { return getLocalBlock(pos); }
        @Override public FluidState getFluidState(BlockPos pos) { return getLocalBlock(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return MAX_LOCAL - MIN_LOCAL; }
        @Override public int getBottomY() { return MIN_LOCAL; }
    };
    private List<Cell> cells = List.of();
    private final BodyReactors reactors = new BodyReactors();
    private final BodyControlCore controlCore = new BodyControlCore();
    public BodyControlCore controlCore() { return controlCore; }
    private final com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons mountedWeapons=new com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons();
    public com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons mountedWeapons(){return mountedWeapons;}
    private List<Cell> visibleCells=List.of();
    private final Map<BlockPos,Integer> faceMasks=new HashMap<>();
    public List<Cell> visibleCells(){return visibleCells;}
    public boolean visibleFace(BlockPos pos,Direction face){return (faceMasks.getOrDefault(pos,63)&(1<<face.getId()))!=0;}
    private record Surface(HybridMesh mesh, boolean visible, List<HybridMesh.Face> clientFaces) {}
    private final Map<BlockPos,Surface> surfaces=new HashMap<>();
    public HybridMesh surface(Cell cell) {
        var surface = surfaces.get(cell.pos());
        return surface == null ? null : surface.mesh();
    }
    public List<HybridMesh.Face> renderSurface(Cell cell) {
        var surface = surfaces.get(cell.pos());
        return surface == null ? List.of() : surface.clientFaces();
    }
    private final Map<BlockPos,BodyBounds> cellBounds=new HashMap<>();
    private final Map<BlockPos,BodyBounds> cellBoundsView=Collections.unmodifiableMap(cellBounds);
    private BodyBounds gravityHull;
    private CompoundCollider collider=new CompoundCollider(List.of());
    private Map<Long,CompoundCollider> colliderSections=Map.of();
    private final AabbTree<BlockPos> blockIndex=new AabbTree<>();
    public Optional<CompoundCollider> colliderSection(BlockPos pos){return Optional.ofNullable(colliderSections.get(D6ChunkPos.ofBlock(pos.getX(),pos.getY(),pos.getZ()).asLong()));}
    public List<BlockPos> localCollisionCandidates(BodyBounds area){return blockIndex.query(area).values();}
    public CompoundCollider collider(){return collider;}
    private Vec3 centre = new Vec3(0, 0, 0);
    private Vec3 pivot = new Vec3(0,0,0);
    private long shapeRevision;
    private D6MassProperties massProperties=new D6MassProperties();
    private final D6PhysicsBody body = new D6PhysicsBody().withLimits(MAX_LINEAR_SPEED, MAX_ANGULAR_SPEED);
    private Quat previousRotation = Quat.IDENTITY;
    private Vec3 previousPhysicsPosition = new Vec3(0,0,0);
    private long physicsTick = Long.MIN_VALUE;
    private boolean simulatedPhysics;
    private boolean materialTransfer;
    // Server provenance only. Placing or assembling a single block cannot manufacture a trophy.
    private boolean separatedModule;
    private boolean loneModule(){
        return cells.size()==1&&cells.getFirst().cut()==null&&BodyMountedWeapons.isWeapon(cells.getFirst().state());
    }
    public Optional<BlockPos> detachedModule(){
        return separatedModule&&!materialTransfer&&!isRemoved()&&getWorld() instanceof ServerWorld&&loneModule()
                ?Optional.of(cells.getFirst().pos()):Optional.empty();
    }
    private int rubbleRest;
    // Evidence of a balanced load is local to a continuous sequence of ordinary ticks.
    // Never serialized or reused across joint solves, teleports or an unloaded volume.
    private GravitySupport gravitySupport;
    private int supportedTicks;
    public int supportedTicks() { return gravitySupport==null ? 0 : supportedTicks; }
    public boolean hasSimulatedPhysics(){return simulatedPhysics;}
    private boolean remoteMotionPaused=true;
    private boolean publishingPhysicsPosition;
    private boolean collisionUnavailable;
    /** Non-ticking entities retain their momentum for resume, but their current contact surface is still. */
    public boolean boardingMotionPaused(){return getWorld().isClient?remoteMotionPaused:physicsTick!=getWorld().getTime();}
    private long portalEpoch;
    private final BodyPortalDisplay displayRotation = new BodyPortalDisplay();
    private double radius = .5;
    private Vec3 longAxis = new Vec3(0, 1, 0);
    private Vec3 localAim=new Vec3(0,0,0);
    private Vec3 pendingTorque = new Vec3(0, 0, 0);
    private boolean gravity;
    private boolean orbitalConstruction;
    private OrbitalReentryThermal.State orbitalThermal = OrbitalReentryThermal.COLD;
    private float remoteReentryHeat;
    private double acceptedThermalSeconds, acceptedThermalExposure;
    private double peakThermalExposure;
    private Vec3 thermalAirflow = NO_GRAVITY, thermalSpin = NO_GRAVITY;
    private int thermalSurfaceCursor;
    private OrbitalHull orbitalHull;
    private UUID orbitalImpactActor;
    private boolean naturalOrbitalDebris;
    private ShellRelease release;

    /** A freshly cut spall is still keyed into its donor. Its sliding contact
     * follows the original voxel faces until the trailing edge is clear. The
     * two independent smoothed meshes can otherwise overlap before tick one. */
    private static final class ShellRelease {
        static final int MAX_TICKS=64;
        final Vec3 normal;
        final List<CompoundCollider> socket;
        double remaining;
        int ticks;

        ShellRelease(List<Cell> cells, Vec3 normal, double remaining, int ticks) {
            this.normal=normal;
            this.remaining=remaining;
            this.ticks=ticks;
            var blocks=new ArrayList<CompoundCollider.Cell>(cells.size());
            for (var cell:cells) {
                var p=cell.pos();
                blocks.add(new CompoundCollider.Cell(p.getX(),p.getY(),p.getZ()));
            }
            socket=List.of(CompoundCollider.cells(blocks));
        }

        static ShellRelease start(List<Cell> cells, Vec3 velocity) {
            if (cells.isEmpty() || cells.size()>160 || velocity.lengthSquared()<1e-9) return null;
            var normal=velocity.normalized();
            if (Math.max(Math.abs(normal.x()),Math.max(Math.abs(normal.y()),Math.abs(normal.z())))<.999999)
                return null;
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            for (var cell:cells) {
                var p=cell.pos();
                double along=p.getX()*normal.x()+p.getY()*normal.y()+p.getZ()*normal.z();
                lo=Math.min(lo,along);hi=Math.max(hi,along);
            }
            return new ShellRelease(cells,normal,hi-lo+1,MAX_TICKS);
        }
    }
    public record OrbitalParent(UUID construction, UUID parent, long parentRevision) {}
    private OrbitalParent orbitalParent;
    public OrbitalParent orbitalParent() { return orbitalParent; }
    public UUID orbitalConstructionId() { return orbitalParent == null ? getUuid() : orbitalParent.construction(); }
    private Vec3 passengerGravity=new Vec3(0,0,0);
    private boolean weightlessRoom;
    public Vec3 passengerGravity(){return passengerGravity;}
    public boolean hasPassengerField(){return weightlessRoom || passengerGravity.lengthSquared()>0;}
    public BodyGravityField passengerField(Vec3 acceleration) {
        if(acceleration.lengthSquared()==0 && !weightlessRoom)return BodyGravityField.NONE;
        var bounds=collider.bounds().orElse(new BodyBounds(new Vec3(-.5,-.5,-.5),new Vec3(.5,.5,.5)));
        // The powered deck can attract approaching passengers. Its unpowered
        // volume ends at the actual hull, without a four-block exterior halo.
        if(acceleration.lengthSquared()==0)return new BodyGravityField(acceleration,bounds);
        var pad=new Vec3(4,4,4);
        return new BodyGravityField(acceleration,new BodyBounds(bounds.min().minus(pad),bounds.max().plus(pad)));
    }
    /** Conventional hulls and legacy saves inherit the ambient field at zero. */
    public void setPassengerGravity(Vec3 acceleration) {
        setPassengerGravity(acceleration,false);
    }
    /** Cabins explicitly retain an inertial interior when their generator goes dark. */
    public void setPassengerRoomGravity(Vec3 acceleration) {
        setPassengerGravity(acceleration,acceleration.lengthSquared()==0);
    }
    private void setPassengerGravity(Vec3 acceleration,boolean weightless) {
        if(getWorld().isClient)throw new IllegalStateException("Ship gravity is server-owned");
        if(weightlessRoom==weightless && passengerGravity.equals(acceleration))return;
        passengerField(acceleration);
        weightlessRoom=weightless;
        passengerGravity=acceleration;dataTracker.set(POSE,pose());BodySpatialIndex.update(this);
    }
    public void setPhysicsGravity(boolean value) {gravity=value;dataTracker.set(POSE,pose());}
    public boolean physicsGravity() {return gravity;}
    public boolean isOrbitalConstruction() {return orbitalConstruction;}
    public float reentryHeat() {
        return getWorld().isClient ? remoteReentryHeat : (float) orbitalThermal.heat();
    }
    public void attributeOrbitalImpact(ServerPlayerEntity actor) {
        if (orbitalConstruction && actor.getWorld() == getWorld()) orbitalImpactActor = actor.getUuid();
    }
    public static boolean supports(BlockState state) {
        if (state.getBlock() instanceof com.terminaldetector.drmd.world.physics.BlastBarrel) return true;
        if (CreateAssembly.shaft(state)) return true;
        var create = CreateAssembly.classify(state);
        if (create != CreateAssembly.Kind.OTHER) return create == CreateAssembly.Kind.MATERIAL;
        if (state.getBlock() instanceof OrganicBlock || state.getBlock() instanceof RigidTerrainBlock
                || state.getBlock() instanceof ReactorPartBlock) return true;
        return state.isOf(Blocks.LEVER) || BodyLocalHatches.supports(state) || BodyLocalDoors.supports(state) || state.getBlock() instanceof com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock || SUPPORTED.contains(state.getBlock()) || BlastStructuralCollapse.buildingMaterial(state) || state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.UNSTABLE_REACTOR) || state.isOf(ModWorldBlocks.SHIP_CAMERA) || state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.SHIP_CONTROL_CORE) || state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.SHIP_THRUSTER) || state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.SHIP_LASER) || state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.SHIP_ROCKET) || state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.LEAVES) || state.isIn(BlockTags.PLANKS);
    }

    public BlockBodyEntity(EntityType<? extends BlockBodyEntity> type, World world) {
        super(type, world); setNoGravity(true);
    }
    @Override public void setPosition(double x,double y,double z) {
        super.setPosition(x,y,z);
        if(body!=null) {
            if(!publishingPhysicsPosition) {
                // An explicit entity placement/teleport is a discontinuity, not a swept
                // path through all intervening chunks and other ships. Momentum is kept.
                body.withPosition(massPosition());previousPhysicsPosition=body.position();previousRotation=body.rotation();
            }
            BodySpatialIndex.update(this);
        }
    }
    /** One conservative envelope per hull, including its last contact pose and finite gravity field.
     * The client reserves the bounded32-command prediction window; no block/section entries. */
    public Optional<BodyBounds> spatialBounds() {
        if(cells.isEmpty())return Optional.empty();
        Vec3 at=massPosition(),start=getWorld().isClient?pure(getLerpedPos(0)).plus(body.rotation().rotate(centre.minus(pivot))):boardingMotionPaused()?at:previousPhysicsPosition;
        double reach=radius;
        if(hasPassengerField()) {
            // A sparse damaged hull's field is a padded local BOX. Its empty corners can lie
            // farther out than any material point, especially after a three-axis rotation.
            var local=passengerField(passengerGravity).localVolume();
            double x=Math.max(Math.abs(local.min().x()-centre.x()),Math.abs(local.max().x()-centre.x()));
            double y=Math.max(Math.abs(local.min().y()-centre.y()),Math.abs(local.max().y()-centre.y()));
            double z=Math.max(Math.abs(local.min().z()-centre.z()),Math.abs(local.max().z()-centre.z()));
            reach=Math.max(reach,Math.sqrt(x*x+y*y+z*z));
        }
        if(getWorld().isClient&&!remoteMotionPaused)reach+=MAX_LINEAR_SPEED*com.terminaldetector.drmd.network.BoardingNetworking.PREDICTION_HISTORY*.05;
        Vec3 r=new Vec3(reach,reach,reach);
        return Optional.of(new BodyBounds(start.minus(r),start.plus(r)).union(new BodyBounds(at.minus(r),at.plus(r))));
    }
    /** Full interior plus the next two physical ticks; loading does not use a material-only
     * sparse index or the client prediction margin. The plan adds its own two-block halo. */
    public BodyBounds loadingBounds() {
        var local=hasPassengerField()?passengerField(passengerGravity).localVolume()
                :collider.bounds().orElseGet(() -> cellBounds.values().stream().reduce(BodyBounds::union).orElseThrow());
        var current=loadingEnvelope(local,massPosition(),rotation());
        var predicted=new D6PhysicsBody().withLimits(MAX_LINEAR_SPEED,MAX_ANGULAR_SPEED).withMass(body.mass()).withInertia(body.inertia())
            .withPosition(massPosition()).withRotation(rotation()).withLinearVelocity(body.linearVelocity()).withAngularMomentum(body.angularMomentum());
        for(int i=0;i<2;i++){predicted.step(.05);current=current.union(loadingEnvelope(local,predicted.position(),predicted.rotation()));}
        return current;
    }
    private BodyBounds loadingEnvelope(BodyBounds local,Vec3 position,Quat rotation) {
        // After damage the saved entity pivot may lie outside the remaining material.
        // Include its actual section so loading geometry can also restore the real UUID.
        var at=position.plus(rotation.rotate(pivot.minus(centre)));var pad=new Vec3(.0001,.0001,.0001);
        return OrientedBox.local(local,position,centre,rotation).bounds().union(new BodyBounds(at.minus(pad),at.plus(pad)));
    }
    @Override protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(SHAPE, new NbtCompound()); builder.add(PATCHES,new NbtCompound()); builder.add(POSE, new NbtCompound());
    }
    public List<Cell> cells() { return cells; }
    public Vec3 localCentre() { return centre; }
    public Vec3 localPivot(){return pivot;}
    public long shapeRevision(){return shapeRevision;}
    public long portalEpoch(){return portalEpoch;}
    public Vec3 massPosition(){return pure(getPos()).plus(body.rotation().rotate(centre.minus(pivot)));}
    public Vec3 renderMassPosition(float delta){return pure(getLerpedPos(delta)).plus(renderRotation(delta).rotate(centre.minus(pivot)));}
    private void positionFromPhysics(){
        Vec3 at=body.position().plus(body.rotation().rotate(pivot.minus(centre)));
        publishingPhysicsPosition=true;try{setPosition(at.x(),at.y(),at.z());}finally{publishingPhysicsPosition=false;}
    }
    private NbtCompound shapeTag(){
        var n=BodyShapeCodec.write(cells);vector(n,"pivot",pivot);n.putLong("revision",shapeRevision);
        if (orbitalParent != null) {
            var origin = new NbtCompound();
            origin.putUuid("construction", orbitalParent.construction());
            origin.putUuid("parent", orbitalParent.parent());
            origin.putLong("parentRevision", orbitalParent.parentRevision());
            n.put("orbitalParent", origin);
        }
        return n;
    }
    public Quat rotation() { return body.rotation(); }
    public Quat previousRotation() { return previousRotation; }
    public Quat renderRotation(float delta) {
        return getWorld().isClient ? displayRotation.sample(age+MathHelper.clamp(delta,0,1)) : body.rotation();
    }
    public double radius() { return radius; }
    public D6PhysicsBody physics() { return body; }
    public com.terminaldetector.drmd.world.contraption.boarding.BodyMotion boardingMotion() {
        Vec3 end=massPosition();
        boolean fresh=!boardingMotionPaused();
        Vec3 start=fresh?previousPhysicsPosition:end;
        Quat before=fresh?previousRotation:body.rotation();
        D6PhysicsBody dynamics=getWorld().isClient?new D6PhysicsBody().withMass(body.mass()).withInertia(body.inertia())
            .withPosition(end).withRotation(body.rotation()).withLinearVelocity(body.linearVelocity()).withAngularMomentum(body.angularMomentum()):body;
        return new com.terminaldetector.drmd.world.contraption.boarding.BodyMotion(getId(),collider,centre,
            start,before,end,body.rotation(),dynamics,passengerField(passengerGravity),!fresh);
    }
    public void publishPhysicsState() {
        BodySpatialIndex.update(this);
        if(!getWorld().isClient){dataTracker.set(POSE,pose());velocityModified=true;}
    }
    /** Physical contact/CCD correction in the same world. Terrain remains authoritative;
     * this never moves a passenger or rebuilds local geometry. */
    public boolean resolveContactPose(Vec3 position,Quat rotation) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread())throw new IllegalStateException("Contact correction is server-owned");
        Vec3 before=body.position();Quat turn=body.rotation();body.withPosition(position).withRotation(rotation);
        if(blocked()){body.withPosition(before).withRotation(turn);return false;}
        positionFromPhysics();setBoundingBox(new Box(getPos(),getPos()).expand(radius));BodySpatialIndex.update(this);return true;
    }
    /** Complete the unelapsed part of a collision tick with the new contact velocity.
     * Frame force impulses were already applied by tick(); do not apply them twice. */
    public void advanceContactRemainder(double seconds) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||!Double.isFinite(seconds)||seconds<0||seconds>.05)
            throw new IllegalArgumentException("one server collision remainder required");
        if(seconds<1e-10)return;
        int steps=Math.max(1,(int)Math.ceil(BodyStepBudget.steps(body,new Vec3(0,0,0),radius,false)*seconds/.05));
        for(int i=0;i<steps;i++) {
            Vec3 before=body.position(),velocity=body.linearVelocity(),momentum=body.angularMomentum();Quat q=body.rotation();body.step(seconds/steps);
            boolean collision=blocked();
            if(collisionUnavailable){body.withPosition(before).withRotation(q).withLinearVelocity(velocity).withAngularMomentum(momentum);physicsTick=Long.MIN_VALUE;break;}
            if(collision&&!gravityContacts(before,q,gravityAcceleration(before))) {
                body.withPosition(before).withRotation(q).withLinearVelocity(new Vec3(0,0,0)).withAngularMomentum(new Vec3(0,0,0));break;
            }
        }
        positionFromPhysics();setBoundingBox(new Box(getPos(),getPos()).expand(radius));BodySpatialIndex.update(this);
    }
    /** Current world pose plus the existing local BVH; no world blocks or chunk loads are read. */
    public BodyCollisionQuery collisionQuery() {
        return new BodyCollisionQuery(collider,massPosition(),centre,body.rotation());
    }

    private void loadShape(NbtCompound tag) {
        Vec3 oldPivot=pivot;var previous=new HashMap<BlockPos,Cell>();for(var c:cells)previous.put(c.pos(),c);
        var nextVolume=new D6Volume<BlockState>(Blocks.AIR.getDefaultState());
        List<Cell> next = new ArrayList<>();
        D6MassProperties mass = new D6MassProperties();
        if(tag.getInt("format")==2)next.addAll(BodyShapeCodec.read(tag));
        else {
            var legacy=CubicBlockCodec.readVolume(tag,1000);
            for(long key:legacy.keys()) {
                var section=D6ChunkPos.fromLong(key);var cube=legacy.cube(section);
                for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
                    var state=cube.get(x,y,z);if(state.isAir())continue;
                    var pos=new BlockPos(section.minBlockX()+x,section.minBlockY()+y,section.minBlockZ()+z);
                    if(!supports(state)||next.size()>=MAX_BLOCKS||!validLocal(pos))throw new IllegalArgumentException("Unsupported or oversized body shape");
                    next.add(new Cell(pos,state));
                }
            }
        }
        reactors.reset();
        for(var cell:next) {
            if (!getWorld().isClient && cell.state().getBlock() instanceof ReactorCoreBlock)
                reactors.loaded(cell.pos(),cell.state(),getWorld().getTime());
            var pos=cell.pos();nextVolume.set(pos.getX(),pos.getY(),pos.getZ(),cell.state());
            var point=new Vec3(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5);
            if(cell.cut()==null)mass.addBlock(point,blockMass(cell.state()));
            else mass.addPartial(point,blockMass(cell.state()),cell.cut().mask());
        }
        cuts.clear();
        cutParts.clear();
        for(var cell:next)if(cell.cut()!=null) {
            cuts.put(cell.pos(),cell.cut());
            cutParts.put(cell.pos(),cutBounds(cell.pos(),cell.cut()));
        }
        volume=nextVolume;
        cells = List.copyOf(next); massProperties=mass;centre = mass.centreOfMass(); body.withMassProperties(mass);
        pivot=tag.contains("pivotx")?vector(tag,"pivot"):centre;shapeRevision=tag.getLong("revision");
        var origin = tag.getCompound("orbitalParent");
        orbitalParent = origin.containsUuid("construction") && origin.containsUuid("parent")
                && origin.contains("parentRevision", NbtElement.LONG_TYPE) && origin.getLong("parentRevision") >= 0
                ? new OrbitalParent(origin.getUuid("construction"), origin.getUuid("parent"), origin.getLong("parentRevision"))
                : null;
        Set<BlockPos> changed=null;
        if(!previous.isEmpty()&&oldPivot.equals(pivot)) {
            changed=new HashSet<>();var remaining=new HashMap<>(previous);
            for(var cell:cells)if(!cell.equals(remaining.remove(cell.pos())))markGeometryNeighbours(changed,cell.pos());
            for(var pos:remaining.keySet())markGeometryNeighbours(changed,pos);
        }
        rebuildGeometry(changed);
    }
    private static void markGeometryNeighbours(Set<BlockPos> dirty,BlockPos pos) {
        for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++)dirty.add(pos.add(x,y,z));
    }
    /** Preserve unaffected surface meshes; rebuild only changed blocks and their 26 neighbours. */
    private void rebuildGeometry(Set<BlockPos> dirty) {
        // A cut across a section seam dirties both sides. The number of other
        // cuts in the body must never switch the contour of this neighbourhood.
        var dirtySections=new HashSet<Long>();
        List<Cell> targets;
        if (dirty==null) {
            surfaces.clear();faceMasks.clear();cellBounds.clear();multipart.clear();blockIndex.clear();
            targets=cells;
            dirtySections.addAll(volume.keys());
        } else {
            targets=new ArrayList<>(Math.min(dirty.size(),cells.size()));
            for (var pos:dirty) {
                var state=getLocalBlock(pos);
                if (state.isAir()) {
                    if(cellBounds.remove(pos)==null)continue;
                    blockIndex.remove(pos);multipart.remove(pos);surfaces.remove(pos);faceMasks.remove(pos);
                } else targets.add(new Cell(pos,state,cuts.get(pos)));
                dirtySections.add(D6ChunkPos.ofBlock(pos.getX(),pos.getY(),pos.getZ()).asLong());
            }
        }
        boolean client=getWorld().isClient;
        // A long bore often repeats the same 27 masks hundreds of times.
        // Share the local-space panel, never the position, material or damage
        // receipt. The lookup lives only for this edit or baseline load.
        Map<HybridMesh.Neighbourhood,Surface> panels=cuts.isEmpty()?null:new HashMap<>();
        for(var cell:targets) {
            BlockState source = cell.state();
            if (source.getBlock() instanceof OrganicBlock organic) source = organic.source();
            else if (cell.cut()==null && !NaturalGeometry.applies(source)) {
                surfaces.remove(cell.pos());
                continue;
            }
            var geometry = cell.cut()==null ? new HybridTerrain.Data(source, MicroGrid.FULL, true) : cutGeometry(cell.pos());
            var key = HybridTerrain.snapshot(localTerrain, cell.pos(), geometry);
            if (cell.cut()!=null) {
                var existing=panels.get(key);
                if(existing!=null) {
                    surfaces.put(cell.pos(),existing);
                    continue;
                }
            }
            var mesh = new HybridMesh(key);
            var faces = client && cell.cut()!=null ? mesh.bodyFaces() : mesh.faces();
            var baked = new Surface(mesh, !faces.isEmpty(), client ? faces : List.of());
            surfaces.put(cell.pos(),baked);
            if(cell.cut()!=null)panels.put(key,baked);
        }
        // Compute visibility only after every neighbour has its new mesh.
        for(var cell:targets) {
            int mask=0;
            for(var direction:Direction.values()) {
                var neighbour=cell.pos().offset(direction);var state=getLocalBlock(neighbour);
                // Smoothed neighbours do not necessarily cover the whole shared face.
                if(surfaces.containsKey(neighbour)||!state.isOpaqueFullCube(localTerrain,neighbour)&&!(cell.state().isOf(Blocks.GLASS)&&state.isOf(Blocks.GLASS)))mask|=1<<direction.getId();
            }
            faceMasks.put(cell.pos(),mask);
            BodyBounds bounds;
            multipart.remove(cell.pos());
            var mesh = surface(cell);
            if (cell.cut()==null && mesh!=null && mesh.axisAware()) {
                var parts = new ArrayList<BodyBounds>();
                for (var shape : mesh.collisionBounds()) {
                    var pos = cell.pos();
                    parts.add(new BodyBounds(new Vec3(pos.getX()+shape.minX(),pos.getY()+shape.minY(),pos.getZ()+shape.minZ()),
                            new Vec3(pos.getX()+shape.maxX(),pos.getY()+shape.maxY(),pos.getZ()+shape.maxZ())));
                }
                multipart.put(cell.pos(), List.copyOf(parts));
            } else if (cell.cut()==null && CreateAssembly.shaft(cell.state())) {
                // The shaft is narrow. Use its real collision, including when the axis rotates.
                var parts = new ArrayList<BodyBounds>();
                var shape = cell.state().getCollisionShape(net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                for (var box : shape.getBoundingBoxes()) parts.add(bounds(box.offset(cell.pos())));
                if (!parts.isEmpty()) multipart.put(cell.pos(), List.copyOf(parts));
            } else if (cell.cut()==null && BlastStructuralCollapse.partialMaterial(cell.state())) {
                var parts = new ArrayList<BodyBounds>();
                for (var box : StructuralMaterials.shape(cell.state()).getBoundingBoxes())
                    parts.add(bounds(box.offset(cell.pos())));
                multipart.put(cell.pos(), List.copyOf(parts));
            }
            var parts = localParts(cell.pos());
            if (parts != null && !parts.isEmpty()) {
                bounds = parts.getFirst();
                for (int i=1; i<parts.size(); i++) bounds=bounds.union(parts.get(i));
            } else if(cell.state().isOf(Blocks.LEVER))bounds=bounds(cell.state().getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN).getBoundingBox().offset(cell.pos()));
            else if(mesh==null)bounds=new BodyBounds(new Vec3(cell.pos().getX(),cell.pos().getY(),cell.pos().getZ()),
                new Vec3(cell.pos().getX()+1,cell.pos().getY()+1,cell.pos().getZ()+1));
            else {
                double x0=Double.POSITIVE_INFINITY,y0=x0,z0=x0,x1=-x0,y1=-x0,z1=-x0;
                for(Vec3 v:surfaceCorners(cell,new Vec3(0,0,0),Quat.IDENTITY)) {
                    v=v.plus(centre);x0=Math.min(x0,v.x());y0=Math.min(y0,v.y());z0=Math.min(z0,v.z());
                    x1=Math.max(x1,v.x());y1=Math.max(y1,v.y());z1=Math.max(z1,v.z());
                }
                bounds=new BodyBounds(new Vec3(x0,y0,z0),new Vec3(x1,y1,z1));
            }
            cellBounds.put(cell.pos(),bounds);blockIndex.update(cell.pos(),bounds);
        }
        orbitalHull = null; // Material edits change the silhouette and can shift the mass centre.
        var sections=dirty==null?new HashMap<Long,CompoundCollider>():new HashMap<>(colliderSections);
        // Rebuild greedy solids and shaped primitives in touched 16-cubes only. The top-level
        // immutable directory is small; unchanged section BVHs survive edits by identity.
        for(long key:dirtySections) {
            var solid=new ArrayList<CompoundCollider.Cell>();var shaped=new ArrayList<BodyBounds>();
            var section=D6ChunkPos.fromLong(key);var cube=volume.cube(section);
            if(cube==null){sections.remove(key);continue;}
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
                var state=cube.get(x,y,z);
                if(state.isAir())continue;
                var pos=new BlockPos(section.minBlockX()+x,section.minBlockY()+y,section.minBlockZ()+z);
                var surface=surfaces.get(pos);
                var mesh=surface == null ? null : surface.mesh();
                var parts=localParts(pos);
                if(parts!=null)shaped.addAll(parts);
                else if(mesh!=null||state.isOf(Blocks.LEVER))shaped.add(cellBounds.get(pos));
                else solid.add(new CompoundCollider.Cell(pos.getX(),pos.getY(),pos.getZ()));
            }
            shaped.addAll(CompoundCollider.mergedCells(solid));
            // A 16³ section of perforated stone can contain more boxes than a single BVH leaf budget.
            if (shaped.isEmpty()) { sections.remove(key); continue; }
            if (shaped.size()<=CompoundCollider.MAX_CELLS) sections.put(key,new CompoundCollider(shaped));
            else {
                var batches=new ArrayList<CompoundCollider>();
                for (int from=0;from<shaped.size();from+=CompoundCollider.MAX_CELLS)
                    batches.add(new CompoundCollider(shaped.subList(from,Math.min(shaped.size(),from+CompoundCollider.MAX_CELLS))));
                sections.put(key,CompoundCollider.sections(batches));
            }
        }
        colliderSections=Map.copyOf(sections);
        collider=CompoundCollider.sections(new TreeMap<>(sections).values());
        // A lone loose shard still needs the normal contact tick to become a rubble pile.
        gravityHull = cells.size()==1 && cells.getFirst().cut()!=null ? null : collider.bounds().orElse(null);

        // The COM and thus the aim point and radius may move even for a tiny
        // cut. Collect these and the ordered draw list in one metadata pass.
        var visible=new ArrayList<Cell>();
        double best=Double.POSITIVE_INFINITY,maxDistanceSquared=0;
        localAim=centre;
        int minX=Integer.MAX_VALUE,minY=Integer.MAX_VALUE,minZ=Integer.MAX_VALUE;
        int maxX=Integer.MIN_VALUE,maxY=Integer.MIN_VALUE,maxZ=Integer.MIN_VALUE;
        for(Cell c:cells) {
            var surface=surfaces.get(c.pos());
            if(surface!=null?surface.visible():faceMasks.getOrDefault(c.pos(),63)!=0)visible.add(c);
            var aim=cellBounds.get(c.pos()).centre();
            double distance=aim.minus(centre).lengthSquared();
            if(distance<best){best=distance;localAim=aim;}
            var midpoint=new Vec3(c.pos.getX()+.5,c.pos.getY()+.5,c.pos.getZ()+.5);
            maxDistanceSquared=Math.max(maxDistanceSquared,Math.max(midpoint.minus(pivot).lengthSquared(),midpoint.minus(centre).lengthSquared()));
            minX=Math.min(minX,c.pos.getX());minY=Math.min(minY,c.pos.getY());minZ=Math.min(minZ,c.pos.getZ());
            maxX=Math.max(maxX,c.pos.getX());maxY=Math.max(maxY,c.pos.getY());maxZ=Math.max(maxZ,c.pos.getZ());
        }
        int sx=cells.isEmpty()?1:maxX-minX+1,sy=cells.isEmpty()?1:maxY-minY+1,sz=cells.isEmpty()?1:maxZ-minZ+1;
        longAxis=sx>=sy&&sx>=sz?new Vec3(1,0,0):sy>=sz?new Vec3(0,1,0):new Vec3(0,0,1);
        visibleCells=Collections.unmodifiableList(visible);
        radius=cells.isEmpty()?.5:Math.sqrt(maxDistanceSquared)+Math.sqrt(3)/2;
    }
    private static List<BodyBounds> cutBounds(BlockPos pos,CellSnapshot cut) {
        var boxes=CarvedBlock.rigidProxy(cut.mask()).boxes();
        var parts=new ArrayList<BodyBounds>(boxes.size());
        for(var b:boxes)parts.add(new BodyBounds(
                new Vec3(pos.getX()+b.minX(),pos.getY()+b.minY(),pos.getZ()+b.minZ()),
                new Vec3(pos.getX()+b.maxX(),pos.getY()+b.maxY(),pos.getZ()+b.maxZ())));
        return parts;
    }

    public BlockState getLocalBlock(BlockPos pos){return !validLocal(pos)?Blocks.AIR.getDefaultState():volume.get(pos.getX(),pos.getY(),pos.getZ());}
    public Map<BlockPos,BodyBounds> localBlockBounds(){return cellBoundsView;}
    /** Cold construction materials only. A placed rigid skin stores its vanilla source in the palette. */
    public static boolean canCutMaterial(BlockState state) {
        return state != null && !(state.getBlock() instanceof OrganicBlock)
                && CarvedBlock.rigidMaterial(OrganicMaterials.materialSource(state));
    }

    private Cell existingCell(BlockPos pos) {
        var state = getLocalBlock(pos);
        return state.isAir() ? null : new Cell(pos, state, localCut(pos));
    }

    /** Subtract in the hull frame. The caller resolves reach and permissions on the server.
     * Removing the last bit belongs to the ordinary break path, not to a replayed chip. */
    public boolean cutLocalBlock(BlockPos local, long expectedShapeRevision, long removeMask) {
        if (!(getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread()
                || materialTransfer || isRemoved() || local == null || !validLocal(local)
                || expectedShapeRevision != shapeRevision || removeMask == 0) return false;
        var pos = local.toImmutable();
        var source = existingCell(pos);
        if (source == null || !canCutMaterial(source.state())) return false;
        var old = source.cut() == null ? new CellSnapshot(MicroGrid.FULL, 0, 0) : source.cut();
        if (old.revision() >= Long.MAX_VALUE - 1) return false;
        var after = old.submit(new EditRequest(old.nextOperation(), old.revision(), removeMask, 0));
        if (after == old || after.mask() == 0) return false;
        var parts = BodyCutTopology.detached(this::existingCell, pos, after);
        if (parts.size() > MAX_NEW_FRAGMENTS_PER_EDIT) return false;

        // A local coordinate can contribute material to several pieces. Take every
        // share from the same post-cut snapshot, then remove their union once.
        var retained = new HashMap<BlockPos, Long>();
        retained.put(pos, after.mask());
        var fragments = new ArrayList<BlockBodyEntity>(parts.size());
        for (var part : parts) {
            var fragmentCells = new ArrayList<Cell>(part.size());
            for (var entry : part.entrySet()) {
                var p = entry.getKey();
                var before = existingCell(p);
                if (before == null) return false;
                long share = entry.getValue();
                long left = retained.getOrDefault(p, occupancy(before));
                if (share == 0 || (share & ~left) != 0) return false;
                retained.put(p, left ^ share);
                fragmentCells.add(portion(before, pos, after, share));
            }
            var fragment = movingFragment(world, fragmentCells);
            if (fragment == null) return false;
            fragments.add(fragment);
        }
        var edits = new ArrayList<LocalEdit>(retained.size());
        for (var entry : retained.entrySet()) {
            var p = entry.getKey();
            if (entry.getValue() == 0) edits.add(new LocalEdit(p, Blocks.AIR.getDefaultState()));
            else {
                var keep = portion(existingCell(p), pos, after, entry.getValue());
                edits.add(new LocalEdit(p, keep.state(), keep.cut()));
            }
        }
        edits.sort(EDIT_ORDER);
        if (!admissibleRebase(edits)) return false;
        return commitEdits(world, new PreparedEdit(edits, fragments));
    }

    private static long occupancy(Cell cell) {
        return cell.cut() == null ? MicroGrid.FULL : cell.cut().mask();
    }

    private static Cell portion(Cell original, BlockPos target, CellSnapshot after, long bits) {
        if (bits == occupancy(original)) return original;
        // A split is part of one edit, regardless of how many bodies the cut creates.
        var cut = original.pos().equals(target)
                ? new CellSnapshot(bits, after.revision(), after.lastOperation())
                : original.cut().replace(bits);
        return new Cell(original.pos(), OrganicMaterials.materialSource(original.state()), cut);
    }

    private static final Comparator<LocalEdit> EDIT_ORDER = Comparator
            .comparing((LocalEdit e) -> !e.state().isAir())
            .thenComparingInt(e -> e.pos().getX()).thenComparingInt(e -> e.pos().getY())
            .thenComparingInt(e -> e.pos().getZ());

    /** Server-only local-grid mutation. COM rebasing preserves every remaining material point. */
    public boolean setLocalBlock(BlockPos pos,BlockState state) {return setLocalBlocks(Map.of(pos,state));}
    /** Atomic damage/construction batch: one mass rebase and one rebuild per dirty section.
     * Validation completes before any grid mutation; no rigid body per block is introduced. */
    public boolean setLocalBlocks(Map<BlockPos,BlockState> edits) {
        return setLocalBlocks(edits,null);
    }
    private boolean setLocalBlocks(Map<BlockPos,BlockState> edits,Vec3d blastOrigin) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread())throw new IllegalStateException("Local edits are server-thread owned");
        if(isRemoved()||materialTransfer||edits.size()>MAX_BLOCKS)return false;
        var changes=new ArrayList<LocalEdit>();int occupied=cells.size();
        for(var entry:edits.entrySet()) {
            var pos=entry.getKey();var state=entry.getValue();
            if(pos==null||state==null||!validLocal(pos)||!state.isAir()&&!supports(state))return false;
            var before=getLocalBlock(pos);if(before.equals(state))continue;
            occupied+=(before.isAir()?1:0)-(state.isAir()?1:0);changes.add(new LocalEdit(pos.toImmutable(),state));
        }
        if(changes.isEmpty()||occupied>MAX_BLOCKS)return false;
        changes.sort(EDIT_ORDER);
        if(!admissibleRebase(changes))return false;
        var prepared=prepareFracture(world,changes);if(prepared==null)return false;
        if(blastOrigin!=null&&cells.size()>1){
            prepared=separateBlastModules(world,prepared,changes,blastOrigin);
            if(prepared==null)return false;
        }
        return commitEdits(world, prepared);
    }

    /** Only directly broken cells belong here. Unsupported survivors already
     * belong to the ordinary topology fragments, at their original local positions. */
    private PreparedEdit separateBlastModules(ServerWorld world,PreparedEdit prepared,List<LocalEdit> broken,Vec3d origin){
        int free=Math.min(8,MAX_NEW_FRAGMENTS_PER_EDIT-prepared.fragments().size());
        if(free<=0)return prepared;
        ArrayList<BlockBodyEntity> fragments=null;
        for(var edit:broken){
            if(!edit.state().isAir()||!BodyMountedWeapons.isWeapon(getLocalBlock(edit.pos()))||localCut(edit.pos())!=null)continue;
            var fragment=movingFragment(world,new ArrayList<>(List.of(existingCell(edit.pos()))));
            if(fragment==null)return null;
            // The original point velocity already includes the parent's impulse.
            // Give the loose game part a short outward nudge to clear its socket.
            var outward=fragment.physicsCentre().subtract(physicsCentre());
            if(outward.lengthSquared()<1e-8)outward=fragment.physicsCentre().subtract(origin);
            var push=outward.normalize().multiply(2);
            if(fragment.physicsVelocity().add(push).lengthSquared()<=MAX_LINEAR_SPEED*MAX_LINEAR_SPEED)
                fragment.applyPhysicsImpulse(fragment.physicsCentre(),push.multiply(fragment.physicsMass()));
            if(fragments==null)fragments=new ArrayList<>(prepared.fragments());
            fragments.add(fragment);
            if(--free==0)break;
        }
        return fragments==null?prepared:new PreparedEdit(prepared.edits(),fragments);
    }

    private boolean commitEdits(ServerWorld world, PreparedEdit prepared) {
        if (shapeRevision > Long.MAX_VALUE - prepared.edits().size()) return false;
        materialTransfer = true;
        try {
            return publishEdits(world, prepared);
        } finally {
            materialTransfer = false;
        }
    }

    private boolean publishEdits(ServerWorld world, PreparedEdit prepared) {
        var changes=prepared.edits();
        boolean wasAssembly=cells.size()>1;
        var fragments=prepared.fragments();NbtCompound saved=fragments.isEmpty()?null:writeNbt(new NbtCompound());
        Vec3 savedPrevious=previousPhysicsPosition,savedTorque=pendingTorque;Quat savedTurn=previousRotation;long savedTick=physicsTick;
        try {
            for (var fragment : fragments) fragment.materialTransfer = true;
            for (var fragment : fragments) {
                if (!world.spawnEntity(fragment) || isRemoved() || fragment.isRemoved()) {
                    fragments.forEach(BlockBodyEntity::discard);
                    return false;
                }
            }
            if (fragments.stream().anyMatch(BlockBodyEntity::isRemoved)) {
                fragments.forEach(BlockBodyEntity::discard);
                return false;
            }
        } catch(RuntimeException failure) {
            fragments.forEach(BlockBodyEntity::discard);
            throw failure;
        } finally {
            for (var fragment : fragments) fragment.materialTransfer = false;
        }
        try {
            var joints = BodyJointRegistry.get(world);
            var motion = joints.containsBody(getUuid()) ? BodyJointRegistry.Motion.of(this) : null;
            mutateLocalBlocks(changes);
            if(shapePatches.size()+changes.size()>=PATCH_LIMIT)resetShapeBaseline();
            else {
                for(var edit:changes) {
                    shapePatches.add(edit.patch());
                }
                var tag=new NbtCompound();tag.putLong("base",baseRevision);tag.putLong("revision",shapeRevision);tag.put("edits",shapePatches.copy());dataTracker.set(PATCHES,tag);
            }
            dataTracker.set(POSE,pose());velocityModified=true;
            // Entity removal untracks all joints. Resolve material ownership first,
            // including the case where the last support was the whole carrier.
            joints.materialChanged(this, fragments, motion);
            BodyJointSystem.materialChanged(this,fragments);
            if(cells.isEmpty())discard();
        }catch(RuntimeException failure) {
            fragments.forEach(BlockBodyEntity::discard);
            if(saved!=null){readNbt(saved);previousPhysicsPosition=savedPrevious;previousRotation=savedTurn;pendingTorque=savedTorque;physicsTick=savedTick;publishPhysicsState();}
            throw failure;
        }
        // A support break can also leave a single existing module on the retained side.
        separatedModule=wasAssembly&&loneModule()&&changes.stream().noneMatch(e->e.pos().equals(cells.getFirst().pos()));
        if(separatedModule)setPhysicsGravity(true);
        mountedWeapons.materialChanged(this,fragments,changes.stream().map(LocalEdit::pos).toList());
        controlCore.materialChanged(this,changes.stream().map(LocalEdit::pos).toList());
        onLocalMaterialChanged(List.copyOf(fragments));return true;
    }
    /** Owner modules observe committed material edits, after the rollback boundary. */
    protected void onLocalMaterialChanged(List<BlockBodyEntity> fragments) {}
    public boolean canUseLocalBlock(BlockPos local){return getLocalBlock(local).getBlock() instanceof ReactorPartBlock || getLocalBlock(local).isOf(ModWorldBlocks.SHIP_CAMERA)||BodyControlCore.isCore(getLocalBlock(local))||getLocalBlock(local).isOf(Blocks.LEVER)||BodyLocalHatches.supports(getLocalBlock(local))||BodyLocalGates.supports(getLocalBlock(local))||BodyLocalDoors.supports(getLocalBlock(local))||com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem.usable(getLocalBlock(local));}
    /** Client routing hint only. Ordinary gun placement/empty-hand behavior is
     * unchanged; the server repeats the real wrench/ownership/material checks. */
    public boolean canUseLocalBlock(BlockPos local,net.minecraft.item.ItemStack held){
        if (getLocalBlock(local).getBlock() instanceof ReactorPartBlock && held.getItem() instanceof net.minecraft.item.BlockItem) return false;
        return canUseLocalBlock(local)
        ||getLocalBlock(local).isOf(ModWorldBlocks.SHIP_LASER)&&held.isOf(ModWorldBlocks.MECHANISM_WRENCH);}
    public boolean useLocalBlock(net.minecraft.server.network.ServerPlayerEntity player,BlockPos local){
        if (getLocalBlock(local).getBlock() instanceof ReactorPartBlock) {
            ReactorPartBlock.inspect(player,local,this::getLocalBlock);
            return true;
        }
        if(BodyLocalHatches.supports(getLocalBlock(local)) || BodyLocalGates.supports(getLocalBlock(local)))return BodyLocalHatches.use(player,this,local);
        if(BodyLocalDoors.supports(getLocalBlock(local)))return BodyLocalDoors.use(player,this,local);
        if(getLocalBlock(local).isOf(ModWorldBlocks.SHIP_LASER))return mountedWeapons.defenseClaims().toggle(player,this,local);
        if (getLocalBlock(local).isOf(ModWorldBlocks.SHIP_CAMERA))
            return com.terminaldetector.drmd.world.mega.BridgeCameraBlock.useLocal(player,this,local);
        if (BodyControlCore.isCore(getLocalBlock(local))) {
            if (!com.terminaldetector.drmd.world.mega.UfoControlSystem.claimCore(player,this,local)) return false;
            if (player.isSneaking() && player.getMainHandStack().isEmpty())
                com.terminaldetector.drmd.world.mega.UfoControlSystem.requestBridge(player);
            return true;
        }
        if(getLocalBlock(local).isOf(Blocks.LEVER)
                && com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.useTerminal(player,this,local))return true;
        return getLocalBlock(local).isOf(Blocks.LEVER)?com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons.useLever(player,this,local):com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem.use(player,this,local);
    }
    private record PreparedEdit(List<LocalEdit> edits,List<BlockBodyEntity> fragments){}
    private static BodyTopology.Cell topology(BlockPos p){return new BodyTopology.Cell(p.getX(),p.getY(),p.getZ());}
    /** Refuse before mutation when rebasing would require a velocity outside the admitted
     * collision budget. Returning false preserves material and momentum instead of clipping it. */
    private boolean admissibleRebase(List<LocalEdit> edits) {
        double mass=body.mass();Vec3 moment=centre.scaled(mass);
        for(var edit:edits) {
            var old=getLocalBlock(edit.pos());
            var point=new Vec3(edit.pos().getX()+.5,edit.pos().getY()+.5,edit.pos().getZ()+.5);
            var cut=localCut(edit.pos());
            double delta=edit.state().isAir()?0:blockMass(edit.state());
            if (edit.cut()!=null) {
                var added=new D6MassProperties().addPartial(point,delta,edit.cut().mask());
                mass+=added.mass();
                moment=moment.plus(added.centreOfMass().scaled(added.mass()));
                delta=0;
            }
            if(cut!=null) {
                var partial=new D6MassProperties().addPartial(point,blockMass(old),cut.mask());
                mass-=partial.mass();
                moment=moment.minus(partial.centreOfMass().scaled(partial.mass()));
            } else if(!old.isAir())delta-=blockMass(old);
            mass+=delta;moment=moment.plus(point.scaled(delta));
        }
        if(mass<1e-9)return true;
        Vec3 shift=body.rotation().rotate(moment.scaled(1/mass).minus(centre));
        return body.linearVelocity().plus(body.angularVelocity().cross(shift)).length()<=MAX_LINEAR_SPEED+1e-8;
    }
    private PreparedEdit prepareFracture(ServerWorld world,List<LocalEdit> edits) {
        if(edits.stream().noneMatch(e->e.state().isAir()))return new PreparedEdit(edits,List.of());
        // A removed leaf cannot break a connection. Keep the ordinary one-block chip cheap.
        if(edits.size()==1) {
            int neighbours=0;for(var direction:Direction.values())if(!getLocalBlock(edits.getFirst().pos().offset(direction)).isAir())neighbours++;
            if(neighbours<2)return new PreparedEdit(edits,List.of());
        }
        var before=new HashSet<BodyTopology.Cell>();var next=new HashMap<BlockPos,Cell>();
        for(var cell:cells){before.add(topology(cell.pos()));next.put(cell.pos(),cell);}
        var removed=new HashSet<BodyTopology.Cell>();
        for(var edit:edits)if(edit.state().isAir()){removed.add(topology(edit.pos()));next.remove(edit.pos());}else next.put(edit.pos(),new Cell(edit.pos(),edit.state()));
        var after=new HashSet<BodyTopology.Cell>();for(var pos:next.keySet())after.add(topology(pos));
        BodyTopology.Result topology;
        if (cuts.isEmpty() && multipart.isEmpty()) {
            topology=BodyTopology.afterRemoval(before,after,removed);
        } else {
            var contacts = new BlastStructuralCollapse.Contacts();
            // Scratch positions only probe existing maps synchronously. No copy of the hull's shape data.
            var a = new BlockPos.Mutable();
            var b = new BlockPos.Mutable();
            topology = BodyTopology.afterRemoval(before, after, removed, (from, to) -> {
                a.set(from.x(),from.y(),from.z());
                b.set(to.x(),to.y(),to.z());
                return contacts.touching(getLocalBlock(a),localCut(a),getLocalBlock(b),localCut(b),
                        to.x()-from.x(),to.y()-from.y(),to.z()-from.z());
            }, (from, to) -> {
                var left = next.get(a.set(from.x(),from.y(),from.z()));
                var right = next.get(b.set(to.x(),to.y(),to.z()));
                return contacts.touching(left.state(),left.cut(),right.state(),right.cut(),
                        to.x()-from.x(),to.y()-from.y(),to.z()-from.z());
            });
        }
        if(topology.detached().isEmpty())return new PreparedEdit(edits,List.of());
        if(topology.detached().size()>MAX_NEW_FRAGMENTS_PER_EDIT)return null;
        var parentEdits=new HashMap<BlockPos,BlockState>();for(var edit:edits)parentEdits.put(edit.pos(),edit.state());
        var fragments=new ArrayList<BlockBodyEntity>();
        for(var component:topology.detached()) {
            var fragmentCells=new ArrayList<Cell>();
            for(var cell:component) {
                var pos=new BlockPos(cell.x(),cell.y(),cell.z());fragmentCells.add(next.get(pos));parentEdits.put(pos,Blocks.AIR.getDefaultState());
            }
            var fragment = movingFragment(world, fragmentCells);
            if (fragment == null) return null;
            fragments.add(fragment);
        }
        var finalEdits=new ArrayList<LocalEdit>();
        for(var edit:parentEdits.entrySet())if(!getLocalBlock(edit.getKey()).equals(edit.getValue()))finalEdits.add(new LocalEdit(edit.getKey(),edit.getValue()));
        finalEdits.sort(EDIT_ORDER);
        if(!admissibleRebase(finalEdits))return null;
        return new PreparedEdit(finalEdits,fragments);
    }
    /** Existing damage is extensive. Moving half the material cannot duplicate the load. */
    private double retainedDamage(BlockPos pos, CellSnapshot part) {
        double previous = materialDamage(pos);
        if (previous <= 0 || part == null) return previous;
        var old = localCut(pos);
        return previous * Long.bitCount(part.mask()) / (old == null ? 64 : Long.bitCount(old.mask()));
    }

    private BlockBodyEntity movingFragment(ServerWorld world, ArrayList<Cell> fragmentCells) {
        fragmentCells.sort(Comparator.comparingInt((Cell c)->c.pos().getX()).thenComparingInt(c->c.pos().getY()).thenComparingInt(c->c.pos().getZ()));
        var fragment=new BlockBodyEntity(ModEntities.BLOCK_BODY,world);fragment.loadShape(BodyShapeCodec.write(fragmentCells));
        fragment.body.withRotation(body.rotation());
        Vec3 shift=body.rotation().rotate(fragment.centre.minus(centre)),position=massPosition().plus(shift);
        fragment.setPosition(position.x(),position.y(),position.z());
        Vec3 velocity=body.linearVelocity().plus(body.angularVelocity().cross(shift));
        if(velocity.length()>MAX_LINEAR_SPEED+1e-8)return null;
        fragment.body.withLinearVelocity(velocity).withAngularVelocity(body.angularVelocity());
        // A fragment is existing moving material, not an unstepped newly assembled floor.
        // Preserve the original tick's material trajectory and freshness. A stale/paused
        // parent remains stale, while a mid-tick cut cannot freeze contacts for one frame.
        fragment.previousRotation=previousRotation;
        fragment.previousPhysicsPosition=previousPhysicsPosition.plus(previousRotation.rotate(fragment.centre.minus(centre)));
        fragment.physicsTick=physicsTick;
        for (var cell : fragmentCells) {
            double damage = retainedDamage(cell.pos(), cell.cut());
            if (damage > 0) fragment.materialDamage.put(cell.pos(), damage);
        }
        fragment.separatedModule=fragment.loneModule();
        fragment.gravity=gravity||fragment.separatedModule;
        fragment.orbitalConstruction = orbitalConstruction;
        if (orbitalConstruction) fragment.orbitalParent = new OrbitalParent(orbitalConstructionId(), getUuid(), shapeRevision);
        fragment.orbitalThermal = new OrbitalReentryThermal.State(orbitalThermal.heat(), 0);
        fragment.orbitalImpactActor = orbitalImpactActor;
        fragment.naturalOrbitalDebris = naturalOrbitalDebris;
        fragment.resetShapeBaseline();fragment.dataTracker.set(POSE,fragment.pose());
        fragment.setBoundingBox(new Box(fragment.getPos(),fragment.getPos()).expand(fragment.radius));
        return fragment;
    }
    /** A mob part has no parent grid. Publish the material once, as an ordinary D6 body. */
    public static boolean releaseMobModule(ServerWorld world,BlockState state,Vec3d at,Vec3d velocity){
        if(!world.getServer().isOnThread()||!BodyMountedWeapons.isWeapon(state)
                ||!Double.isFinite(at.lengthSquared())||!Double.isFinite(velocity.lengthSquared())
                ||velocity.lengthSquared()>MAX_LINEAR_SPEED*MAX_LINEAR_SPEED)return false;
        var occupied=new Box(at,at).expand(.5);
        var entity=new BlockBodyEntity(ModEntities.BLOCK_BODY,world);
        if(!entity.collisionRegionAvailable(occupied)
                ||world.getBlockCollisions(entity,occupied.contract(1e-6)).iterator().hasNext())return false;
        entity.gravity=true;
        entity.separatedModule=true;
        entity.body.withLinearVelocity(pure(velocity));
        entity.initializeLocal(List.of(new Cell(BlockPos.ORIGIN,state)),at.add(-.5,-.5,-.5));
        entity.materialTransfer=true;
        boolean accepted=false;
        try{
            accepted=world.spawnEntity(entity)&&!entity.isRemoved();
            return accepted;
        }finally{
            entity.materialTransfer=false;
            if(!accepted){BodySpatialIndex.untrack(entity);entity.discard();}
        }
    }
    private void resetShapeBaseline() {
        baseRevision=shapeRevision;shapePatches=new NbtList();
        dataTracker.set(SHAPE,shapeTag());dataTracker.set(PATCHES,new NbtCompound());
    }
    /** Replicate the surviving shape in the same bounded patch journal as whole blocks.
     * Late joiners replay the same absolute masks, never an additional subtraction. */
    private record LocalEdit(BlockPos pos,BlockState state,CellSnapshot cut) {
        LocalEdit(BlockPos pos, BlockState state) { this(pos, state, null); }

        NbtCompound patch() {
            var patch = new NbtCompound();
            patch.putInt("pos",BodyShapeCodec.pack(pos));
            patch.put("state",NbtHelper.fromBlockState(state));
            if (cut != null) patch.putLongArray("cut", new long[]{
                    CellSnapshot.SCHEMA, cut.mask(), cut.revision(), cut.lastOperation()});
            return patch;
        }

        static LocalEdit read(NbtCompound patch) {
            var pos = BodyShapeCodec.unpack(patch.getInt("pos"));
            var state = NbtHelper.toBlockState(net.minecraft.registry.Registries.BLOCK.getReadOnlyWrapper(),
                    patch.getCompound("state"));
            if (!patch.contains("cut")) return new LocalEdit(pos,state);
            long[] data = patch.getLongArray("cut");
            if (data.length != 4 || data[0] != CellSnapshot.SCHEMA)
                throw new IllegalArgumentException("Invalid body cut patch");
            return new LocalEdit(pos,state,new CellSnapshot(data[1],data[2],data[3]));
        }
    }
    /** One received journal batch rebuilds each dirty section once. Mass rebasing preserves the
     * same material velocity field as sequential edits, without N full hull rebuilds on join. */
    private void mutateLocalBlocks(List<LocalEdit> changes) {
        if(changes.isEmpty())return;
        var next=new HashMap<BlockPos,Cell>();for(var cell:cells)next.put(cell.pos(),cell);
        for(var edit:changes) {
            var before=next.get(edit.pos());
            if(!validLocal(edit.pos())||!edit.state().isAir()&&!supports(edit.state())
                ||(before==null?edit.state().isAir():before.state().equals(edit.state()) && edit.cut()==null))
                throw new IllegalArgumentException("invalid body patch state");
            if (edit.cut()!=null && (before==null || !canCutMaterial(before.state())
                    || !OrganicMaterials.materialSource(before.state()).equals(edit.state())
                    || (edit.cut().mask() & ~occupancy(before)) != 0 || edit.cut().mask()==occupancy(before)))
                throw new IllegalArgumentException("non-subtractive body patch");
            if(edit.state().isAir())next.remove(edit.pos());
            else next.put(edit.pos(),new Cell(edit.pos(),edit.state(),edit.cut()));
            if(next.size()>MAX_BLOCKS)throw new IllegalArgumentException("body patch block budget");
        }
        Vec3 origin=massPosition(),spin=body.angularVelocity(),velocity=body.linearVelocity(),oldCentre=centre;
        var dirty=new HashSet<BlockPos>();
        for(var edit:changes) {
            var pos=edit.pos();var before=getLocalBlock(pos);
            if (release!=null && (before.isAir() || edit.state().isAir() || edit.cut()!=null
                    || !NaturalGeometry.applies(edit.state()))) release=null;
            var point=new Vec3(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5);
            // Operating a hinge or changing the orientation does not repair the material.
            double damage = edit.cut()!=null ? retainedDamage(pos,edit.cut())
                    : before.isOf(edit.state().getBlock()) ? materialDamage(pos) : 0;
            var removedCut=cuts.remove(pos);
            if(removedCut!=null) {
                cutParts.remove(pos);
                massProperties.removePartial(point,blockMass(before),removedCut.mask());
            }
            else if(!before.isAir())massProperties.addBlock(point,-blockMass(before));
            if (edit.cut()!=null) {
                massProperties.addPartial(point,blockMass(edit.state()),edit.cut().mask());
                cuts.put(pos,edit.cut());
                cutParts.put(pos,cutBounds(pos,edit.cut()));
            } else if(!edit.state().isAir()) massProperties.addBlock(point,blockMass(edit.state()));
            volume.set(pos.getX(),pos.getY(),pos.getZ(),edit.state());
            if (!getWorld().isClient && (before.getBlock() instanceof ReactorPartBlock
                    || edit.state().getBlock() instanceof ReactorPartBlock))
                reactors.changed(this,pos,before,edit.state());
            if (damage>0) materialDamage.put(pos,damage); else materialDamage.remove(pos);
            markGeometryNeighbours(dirty,pos);
        }
        var ordered=new ArrayList<>(next.values());ordered.sort(Comparator.comparingInt((Cell c)->c.pos().getX()).thenComparingInt(c->c.pos().getY()).thenComparingInt(c->c.pos().getZ()));
        cells=List.copyOf(ordered);centre=massProperties.centreOfMass();
        Vec3 shift=body.rotation().rotate(centre.minus(oldCentre));
        body.withMassProperties(massProperties).withPosition(origin.plus(shift))
            .withLinearVelocity(velocity.plus(spin.cross(shift))).withAngularVelocity(spin);
        previousPhysicsPosition=previousPhysicsPosition.plus(previousRotation.rotate(centre.minus(oldCentre)));
        rebuildGeometry(dirty);shapeRevision+=changes.size();
        setBoundingBox(new Box(getPos(),getPos()).expand(radius));BodySpatialIndex.update(this);
    }
    private void receiveShape(boolean baselineChanged) {
        Vec3 before=centre;
        if(baselineChanged) {
            var tag=dataTracker.get(SHAPE);loadShape(tag);baseRevision=shapeRevision;
            body.withPosition(massPosition());
        }
        var patches=dataTracker.get(PATCHES);
        if(patches.contains("base")&&patches.getLong("base")==baseRevision) {
            var edits=patches.getList("edits",NbtElement.COMPOUND_TYPE);
            if(edits.size()>=PATCH_LIMIT||patches.getLong("revision")!=baseRevision+edits.size())throw new IllegalArgumentException("invalid body patch journal");
            int begin=(int)(shapeRevision-baseRevision);
            if(begin<0||begin>edits.size())throw new IllegalArgumentException("body patch revision regression");
            var changes=new ArrayList<LocalEdit>();
            for(int i=begin;i<edits.size();i++) {
                changes.add(LocalEdit.read(edits.getCompound(i)));
            }
            mutateLocalBlocks(changes);
        }
        setBoundingBox(new Box(getPos(),getPos()).expand(radius));BodySpatialIndex.update(this);clientShapeListener.accept(this,before);
    }
    private static double blockMass(BlockState state){return state.isIn(BlockTags.LEAVES) ? .08 : CarvedBlock.materialProfile(state).density();}
    @Override public void onTrackedDataSet(TrackedData<?> data) {
        super.onTrackedDataSet(data);
        if (getWorld().isClient && body != null) {
            if (SHAPE.equals(data)||PATCHES.equals(data))receiveShape(SHAPE.equals(data));
            if (POSE.equals(data)) {
                var incoming=dataTracker.get(POSE);if(!incoming.contains("qw"))return;
                var q=new Quat(incoming.getDouble("qx"),incoming.getDouble("qy"),incoming.getDouble("qz"),incoming.getDouble("qw"));
                var origin=incoming.contains("originx")?vector(incoming,"origin"):null;
                var update=displayRotation.receivePose(incoming.getLong("portalEpoch"),q,origin,age);
                if(!update.accepted())return;
                previousRotation=body.rotation();readPose(incoming);
                if(update.discontinuity())snapPortalDisplay(update.snapOrigin());
            }
            BodySpatialIndex.update(this);
        }
    }
    private NbtCompound pose() {
        NbtCompound tag = new NbtCompound();
        Quat q = body.rotation(); tag.putDouble("qx", q.x()); tag.putDouble("qy", q.y());
        tag.putDouble("qz", q.z()); tag.putDouble("qw", q.w());
        tag.putLong("portalEpoch",portalEpoch);vector(tag,"origin",pure(getPos()));
        tag.putBoolean("gravity",gravity);
        if (orbitalConstruction) tag.putBoolean("orbitalConstruction", true);
        int heat = trackedReentryHeat();
        if (heat > 0) tag.putByte("reentryHeat", (byte) heat);
        tag.putBoolean("motionPaused",boardingMotionPaused());
        vector(tag,"passengerGravity",passengerGravity);
        if(weightlessRoom)tag.putBoolean("weightlessRoom",true);
        vector(tag, "v", body.linearVelocity()); vector(tag, "l", body.angularMomentum());
        return tag;
    }
    private static void vector(NbtCompound n, String key, Vec3 v) {
        n.putDouble(key + "x", v.x()); n.putDouble(key + "y", v.y()); n.putDouble(key + "z", v.z());
    }
    private static Vec3 vector(NbtCompound n, String key) {
        Vec3 v = new Vec3(n.getDouble(key + "x"), n.getDouble(key + "y"), n.getDouble(key + "z"));
        if (!Double.isFinite(v.lengthSquared())) throw new IllegalArgumentException("non-finite body vector");
        return v;
    }
    private void readPose(NbtCompound n) {
        if (!n.contains("qw")) return;
        portalEpoch=n.getLong("portalEpoch");
        gravity=n.getBoolean("gravity");
        orbitalConstruction = n.getBoolean("orbitalConstruction");
        remoteReentryHeat = orbitalConstruction ? MathHelper.clamp(n.getByte("reentryHeat"), 0, 32) / 32f : 0;
        remoteMotionPaused=n.getBoolean("motionPaused");
        passengerGravity=vector(n,"passengerGravity");
        weightlessRoom=n.getBoolean("weightlessRoom")&&passengerGravity.lengthSquared()==0;
        passengerField(passengerGravity);
        Quat q = new Quat(n.getDouble("qx"), n.getDouble("qy"), n.getDouble("qz"), n.getDouble("qw"));
        if (!Double.isFinite(q.x()*q.x()+q.y()*q.y()+q.z()*q.z()+q.w()*q.w())) throw new IllegalArgumentException("non-finite rotation");
        body.withRotation(q).withLinearVelocity(vector(n, "v")).withAngularMomentum(vector(n, "l")).withPosition(massPosition());
    }
    /** Reconstruct the tensor of the stored palette before moving the velocity
     * reference point. The entity pivot, world-space grid and spin stay fixed. */
    private void migrateMaterialPose(NbtCompound shape,int version) {
        if (version >= RigidMaterial.MASS_VERSION) return;
        if (cells.stream().noneMatch(cell -> {
            var material=CarvedBlock.materialProfile(cell.state());
            return material.densityAt(version)!=material.density();
        })) return;
        var old = new D6MassProperties();
        for (var cell : cells) {
            var pos = cell.pos();
            var point = new Vec3(pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5);
            double mass = cell.state().isIn(BlockTags.LEAVES) ? .08 : CarvedBlock.materialProfile(cell.state()).densityAt(version);
            if (cell.cut() == null) old.addBlock(point, mass);
            else old.addPartial(point, mass, cell.cut().mask());
        }
        if (!shape.contains("pivotx")) pivot = old.centreOfMass();
        var spin = new D6PhysicsBody().withMassProperties(old).withRotation(body.rotation())
                .withAngularMomentum(body.angularMomentum()).angularVelocity();
        var shift = body.rotation().rotate(centre.minus(old.centreOfMass()));
        body.withAngularVelocity(spin).withLinearVelocity(body.linearVelocity().plus(spin.cross(shift)));
    }

    @Override protected void readCustomDataFromNbt(NbtCompound n) {
        controlCore.attachMech(com.terminaldetector.drmd.world.contraption.mech.MechPilot.read(n.getCompound("mechPilot")));
        var shape = n.getCompound("shape");
        gravitySupport=null;
        loadShape(shape); readPose(n.getCompound("body"));
        migrateMaterialPose(shape,n.getInt("materialMassVersion"));
        var thermal = n.getCompound("orbitalThermal");
        orbitalThermal = orbitalConstruction
                ? new OrbitalReentryThermal.State(thermal.getDouble("heat"), thermal.getDouble("wear"))
                : OrbitalReentryThermal.COLD;
        thermalSurfaceCursor = orbitalConstruction ? MathHelper.clamp(thermal.getInt("sample"), 0, MAX_BLOCKS) : 0;
        naturalOrbitalDebris = orbitalConstruction && orbitalParent != null && n.getBoolean("naturalOrbitalDebris");
        release=null;
        if (naturalOrbitalDebris && n.contains("shellRelease")) {
            var saved=n.getCompound("shellRelease");
            var slide=ShellRelease.start(cells,vector(saved,"normal"));
            double left=saved.getDouble("remaining");
            int ticks=saved.getInt("ticks");
            if (slide!=null && left>0 && left<=slide.remaining && ticks>0 && ticks<=ShellRelease.MAX_TICKS) {
                slide.remaining=left;slide.ticks=ticks;release=slide;
            }
        }
        orbitalImpactActor = orbitalConstruction && n.containsUuid("orbitalImpactActor") ? n.getUuid("orbitalImpactActor") : null;
        mountedWeapons.read(this,n.getCompound("mountedWeapons"));
        separatedModule=n.getBoolean("separatedModule")&&loneModule();
        materialDamage.clear();var damage=n.getList("materialDamage",net.minecraft.nbt.NbtElement.COMPOUND_TYPE);
        for(int i=0;i<Math.min(damage.size(),MAX_BLOCKS);i++) {
            var entry=damage.getCompound(i);var pos=BodyShapeCodec.unpack(entry.getInt("pos"));double amount=entry.getDouble("damage");
            if(validLocal(pos)&&!getLocalBlock(pos).isAir()&&Double.isFinite(amount)&&amount>0&&amount<materialStrength(pos))materialDamage.put(pos,amount);
        }
        body.withPosition(massPosition()); previousRotation = body.rotation();
        displayRotation.reset(portalEpoch,body.rotation(),age);
        resetShapeBaseline(); dataTracker.set(POSE, pose());BodySpatialIndex.update(this);
    }
    @Override protected void writeCustomDataToNbt(NbtCompound n) {
        if (controlCore.mech()!=null) n.put("mechPilot",controlCore.mech().write());
        n.putInt("materialMassVersion", RigidMaterial.MASS_VERSION);
        n.put("shape", shapeTag()); n.put("body", pose());n.put("mountedWeapons",mountedWeapons.write(this));
        if(separatedModule&&loneModule())n.putBoolean("separatedModule",true);
        if (orbitalThermal.heat() > 0 || orbitalThermal.wear() > 0) {
            var thermal = new NbtCompound();
            thermal.putDouble("heat", orbitalThermal.heat());
            thermal.putDouble("wear", orbitalThermal.wear());
            if (thermalSurfaceCursor > 0) thermal.putInt("sample", thermalSurfaceCursor);
            n.put("orbitalThermal", thermal);
        }
        if (naturalOrbitalDebris) n.putBoolean("naturalOrbitalDebris", true);
        if (release!=null) {
            var saved=new NbtCompound();
            vector(saved,"normal",release.normal);
            saved.putDouble("remaining",release.remaining);
            saved.putInt("ticks",release.ticks);
            n.put("shellRelease",saved);
        }
        if (orbitalImpactActor != null) n.putUuid("orbitalImpactActor", orbitalImpactActor);
        var damage=new NbtList();
        materialDamage.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{var cell=new NbtCompound();cell.putInt("pos",BodyShapeCodec.pack(entry.getKey()));cell.putDouble("damage",entry.getValue());damage.add(cell);});
        n.put("materialDamage",damage);
    }
    public static BlockBodyEntity assemble(ServerWorld world, BlockPos from, BlockPos to) {
        BlockPos min = new BlockPos(Math.min(from.getX(), to.getX()), Math.min(from.getY(), to.getY()), Math.min(from.getZ(), to.getZ()));
        BlockPos max = new BlockPos(Math.max(from.getX(), to.getX()), Math.max(from.getY(), to.getY()), Math.max(from.getZ(), to.getZ()));
        if (max.getX() - min.getX() >= MAX_ASSEMBLY_EDGE || max.getY() - min.getY() >= MAX_ASSEMBLY_EDGE || max.getZ() - min.getZ() >= MAX_ASSEMBLY_EDGE)
            throw new IllegalArgumentException("Selection must fit 128 x 128 x 128");
        Map<BlockPos, BlockState> original = new LinkedHashMap<>();
        var access = com.terminaldetector.drmd.world.access.WorldAccess.of(world);
        boolean hasCreate = false;
        for (BlockPos cursor : BlockPos.iterate(min, max)) {
            BlockPos p = cursor.toImmutable();
            var snapshot=access.readIfLoaded(p);
            if(snapshot.isEmpty() || !world.getWorldBorder().contains(p) || world.isOutOfHeightLimit(p))
                throw new IllegalArgumentException("Selection must be inside loaded world bounds");
            BlockState state=snapshot.get();
            if (state.isAir()) continue;
            hasCreate |= CreateAssembly.shaft(state) || CreateAssembly.classify(state) == CreateAssembly.Kind.MATERIAL;
            if (original.size() >= MAX_BLOCKS || (!(state.getBlock() instanceof CarvedBlock)
                    && (!supports(state) || !CreateAssembly.transferable(state, world.getBlockEntity(p)))))
                throw new IllegalArgumentException("Up to 32768 supported inert blocks, including logs, leaves and planks");
            original.put(p, state);
        }
        if (original.isEmpty()) throw new IllegalArgumentException("Empty selection");
        var seed = original.keySet().iterator().next();
        if (hasCreate && !CreateAssembly.connected(world, original, seed, seed))
            throw new IllegalArgumentException("Create assembly requires dry, transferable blocks joined across the remaining material");
        return assembleSelection(world,original);
    }
    /** Local blueprint construction for the existing BlockBody runtime. No temporary world
     * copy, terrain scan, dimension or rigid body per block is involved. */
    public static BlockBodyEntity createLocal(ServerWorld world,List<Cell> cells,Vec3d gridOrigin) {
        return createLocal(world,cells,gridOrigin,Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
    }
    /** Spawn a real local grid in an already moving frame, initialized before tracking. */
    public static BlockBodyEntity createLocal(ServerWorld world,List<Cell> cells,Vec3d gridOrigin,Quat rotation,Vec3d originVelocity,Vec3d angularVelocity) {
        return createLocal(world,cells,gridOrigin,rotation,originVelocity,angularVelocity,null);
    }
    /** A saved catalogue may reserve the entity identity before first materialization. */
    public static BlockBodyEntity createLocal(ServerWorld world,List<Cell> cells,Vec3d gridOrigin,Quat rotation,Vec3d originVelocity,Vec3d angularVelocity,UUID identity) {
        return createLocal(world, cells, gridOrigin, rotation, originVelocity, angularVelocity, identity, false);
    }
    /** An authored orbital grid uses the same registered physics body, enabled before tracking. */
    public static BlockBodyEntity createOrbitalConstruction(ServerWorld world, List<Cell> cells, Vec3d gridOrigin,
                                                           Vec3d originVelocity, Vec3d angularVelocity) {
        return createLocal(world, cells, gridOrigin, Quat.IDENTITY, originVelocity, angularVelocity, null, true);
    }
    private static BlockBodyEntity createLocal(ServerWorld world, List<Cell> cells, Vec3d gridOrigin, Quat rotation,
                                               Vec3d originVelocity, Vec3d angularVelocity, UUID identity,
                                               boolean orbitalConstruction) {
        BodyBounds.finite(pure(gridOrigin));BodyBounds.finite(pure(originVelocity));BodyBounds.finite(pure(angularVelocity));
        new OrientedBox(new Vec3(0,0,0),new Vec3(1,1,1),rotation);
        if(!world.getServer().isOnThread()||cells.isEmpty())throw new IllegalArgumentException("nonempty server-owned body required");
        if(identity!=null&&(world.getEntity(identity)!=null||BodySpatialIndex.find(world,identity).isPresent()))
            throw new IllegalStateException("Body identity is already in use");
        var entity=new BlockBodyEntity(ModEntities.BLOCK_BODY,world);
        if(identity!=null)entity.setUuid(identity);
        entity.orbitalConstruction = orbitalConstruction;
        entity.initializeLocal(cells,gridOrigin);
        var offset=rotation.rotate(entity.centre);entity.body.withRotation(rotation).withPosition(pure(gridOrigin).plus(offset))
            .withLinearVelocity(pure(originVelocity).plus(pure(angularVelocity).cross(offset))).withAngularVelocity(pure(angularVelocity));
        entity.positionFromPhysics();entity.previousPhysicsPosition=entity.body.position();entity.previousRotation=entity.body.rotation();
        entity.dataTracker.set(POSE,entity.pose());entity.setBoundingBox(new Box(entity.getPos(),entity.getPos()).expand(entity.radius));
        if(!world.spawnEntity(entity)) {
            BodySpatialIndex.untrack(entity);
            entity.discard();
            throw new IllegalStateException("Could not spawn body");
        }
        return entity;
    }
    /** Initialize an existing registered hull subtype without spawning a second entity or writing world blocks. */
    protected final void initializeLocal(List<Cell> blueprint,Vec3d gridOrigin) {
        BodyBounds.finite(pure(gridOrigin));
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||blueprint.isEmpty()||!cells.isEmpty())throw new IllegalStateException("An empty server-owned hull is required");
        loadShape(BodyShapeCodec.write(blueprint));
        setPosition(gridOrigin.x+centre.x(),gridOrigin.y+centre.y(),gridOrigin.z+centre.z());
        body.withPosition(massPosition());previousPhysicsPosition=body.position();previousRotation=body.rotation();
        resetShapeBaseline();dataTracker.set(POSE,pose());setBoundingBox(new Box(getPos(),getPos()).expand(radius));BodySpatialIndex.update(this);
    }
    /** Exact sparse selection: neighbouring machines and terrain outside the selection stay untouched. */
    public static BlockBodyEntity assembleSelection(ServerWorld world,Map<BlockPos,BlockState> original) {
        return assembleIslands(world, original, Map.of());
    }

    /** Only SupportLossQueue may transfer a strict subset of an existing cell.
     * Each entry is the union of the islands reached in one connected component. */
    static BlockBodyEntity assembleIslands(ServerWorld world,Map<BlockPos,BlockState> original,Map<BlockPos,Long> islands) {
        return assembleSelection(world, original, null, null, Vec3d.ZERO, Vec3d.ZERO, islands);
    }

    /** Transfer an actual piece of an authored orbital body and reserve its identity before tracking. */
    public static BlockBodyEntity detachOrbitalMaterial(ServerWorld world, Map<BlockPos,BlockState> original,
            UUID identity, UUID source, Vec3d linearVelocity, Vec3d angularVelocity) {
        Objects.requireNonNull(source);
        Objects.requireNonNull(identity);
        if (world.getEntity(identity) != null || BodySpatialIndex.find(world, identity).isPresent())
            throw new IllegalStateException("Debris identity already materialized");
        BodyBounds.finite(pure(linearVelocity));
        BodyBounds.finite(pure(angularVelocity));
        return assembleSelection(world, original, identity, source, linearVelocity, angularVelocity, Map.of());
    }

    /** Recheck object identity as well as the snapshot after reentrant spawn/removal hooks. */
    private record Displaced(CarvedBlockEntity owner, BlockState material, CellSnapshot cut, CellSnapshot retained) {
        boolean current(BlockEntity candidate) {
            return owner==candidate && supportsCarved(owner) && material==owner.source() && owner.geometry()==cut;
        }
    }

    private static BlockBodyEntity assembleSelection(ServerWorld world, Map<BlockPos,BlockState> requested,
            UUID identity, UUID source, Vec3d linearVelocity, Vec3d angularVelocity, Map<BlockPos,Long> islands) {
        if(!world.getServer().isOnThread())throw new IllegalStateException("Assembly requires the server thread");
        if(requested.isEmpty() || requested.size()>MAX_BLOCKS)throw new IllegalArgumentException("Select 1..32768 inert blocks");
        // Spawn hooks can re-enter assembly or edit the caller's selection.
        var original = new LinkedHashMap<BlockPos,BlockState>();
        requested.forEach((p,state)->original.put(p.toImmutable(),state));
        var access = com.terminaldetector.drmd.world.access.WorldAccess.of(world);
        if(!BodyLocalDoors.completeSelection(original))throw new IllegalArgumentException("Select both matching halves of each wooden door");
        int mx=original.keySet().stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int my=original.keySet().stream().mapToInt(BlockPos::getY).min().orElseThrow();
        int mz=original.keySet().stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        BlockPos min=new BlockPos(mx,my,mz);
        var shape=new ArrayList<Cell>(original.size());
        var displaced=new HashMap<BlockPos,Displaced>();
        int maxX=mx,maxY=my,maxZ=mz;
        var registry=BodyJointRegistry.get(world);
        for(var e:original.entrySet()) {
            var p=e.getKey();var state=e.getValue();var local=p.subtract(min);
            maxX=Math.max(maxX,p.getX());maxY=Math.max(maxY,p.getY());maxZ=Math.max(maxZ,p.getZ());

            var snapshot=access.readIfLoaded(p);
            if(snapshot.isEmpty() || world.isOutOfHeightLimit(p) || !world.getWorldBorder().contains(p)
                || registry.occupiedSocket(p) || !snapshot.get().equals(state)
                || local.getX()>=MAX_ASSEMBLY_EDGE || local.getY()>=MAX_ASSEMBLY_EDGE || local.getZ()>=MAX_ASSEMBLY_EDGE)
                throw new IllegalArgumentException("Unsupported, changed, unloaded or oversized selection");
            var owner=world.getBlockEntity(p);
            if(state.getBlock() instanceof CarvedBlock && owner instanceof CarvedBlockEntity carved && supportsCarved(carved)) {
                var cut=carved.geometry();
                long moved = islands.getOrDefault(p, cut.mask());
                if (moved == 0 || (moved & ~cut.mask()) != 0)
                    throw new IllegalArgumentException("Invalid island at " + p);
                CellSnapshot retained = moved == cut.mask() ? null : cut.replace(cut.mask() ^ moved);
                displaced.put(p,new Displaced(carved,carved.source(),cut,retained));
                shape.add(new Cell(local,carved.source(),cut.replace(moved)));
            } else {
                if(!supports(state) || !CreateAssembly.transferable(state,owner))
                    throw new IllegalArgumentException("Unsupported assembly material at "+p);
                shape.add(new Cell(local,state));
            }
        }
        CreateAssembly.rejectGlue(world,original.keySet(),min,new BlockPos(maxX,maxY,maxZ));
        BlockBodyEntity entity = new BlockBodyEntity(ModEntities.BLOCK_BODY, world);
        if (identity != null) entity.setUuid(identity);
        entity.loadShape(BodyShapeCodec.write(shape));
        if (original.size() == 1 && displaced.containsKey(min) && displaced.get(min).retained() == null
                && displaced.get(min).owner().rubble()) BodyLanding.markLoosePile(entity);
        if (source != null) {
            entity.orbitalParent = new OrbitalParent(source, source, 1);
            entity.orbitalConstruction = true;
            entity.naturalOrbitalDebris = true;
            entity.release=ShellRelease.start(entity.cells,pure(linearVelocity));
            entity.body.withLinearVelocity(pure(linearVelocity)).withAngularVelocity(pure(angularVelocity));
        }
        entity.setPosition(min.getX()+entity.centre.x(), min.getY()+entity.centre.y(), min.getZ()+entity.centre.z());
        entity.body.withPosition(pure(entity.getPos()));
        entity.resetShapeBaseline();
        entity.dataTracker.set(POSE, entity.pose());
        var attempted = new ArrayList<BlockPos>(original.size());
        entity.materialTransfer = true;
        try {
            if (!world.spawnEntity(entity)) throw new IllegalArgumentException("Could not spawn body");
            for (BlockPos p : original.keySet()) {
                if (entity.isRemoved() || registry.occupiedSocket(p)
                        || access.readIfLoaded(p).filter(original.get(p)::equals).isEmpty()
                        || (displaced.containsKey(p) ? !displaced.get(p).current(world.getBlockEntity(p))
                                                     : !CreateAssembly.transferable(original.get(p),world.getBlockEntity(p))))
                    throw new IllegalStateException("Assembly source changed at " + p);
                attempted.add(p);
                var split = displaced.get(p);
                if (split != null && split.retained() != null) {
                    if (!split.owner().exchangeRigid(world, split.cut(), split.retained()))
                        throw new IllegalStateException("Island source changed at " + p);
                    continue;
                }
                // A gun/support can precede its selected lever in the caller's order.
                // Quiet ownership transfer must not let a vanilla shape update drop
                // that dependent cell before its own removal. Publish only after all
                // selected material has moved, as in ServerBlockEdits.quietWrite.
                if (!world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.FORCE_STATE)
                        || access.readIfLoaded(p)
                            .filter(BlockState::isAir).isEmpty())
                    throw new IllegalStateException("Assembly blocked at " + p);
            }
            if (entity.isRemoved()) throw new IllegalStateException("Assembly body removed during transfer");
            for(BlockPos p:original.keySet()) {
                var split = displaced.get(p);
                var current = access.readIfLoaded(p);
                if (split != null && split.retained() != null) {
                    if (current.filter(original.get(p)::equals).isEmpty()
                            || world.getBlockEntity(p) != split.owner() || split.owner().geometry() != split.retained())
                        throw new IllegalStateException("Retained material changed at " + p);
                } else if (current.filter(BlockState::isAir).isEmpty())
                    throw new IllegalStateException("Assembly changed before publication at "+p);
            }
        } catch (RuntimeException failure) {
            boolean restored=true;
            try {
                // Only undo our own clears. A hook may have replaced a later source
                // with a live machine, or moved it into a different contraption.
                for(var p:attempted) {
                    var state=original.get(p);
                    try {
                        var current=access.readIfLoaded(p);
                        var split = displaced.get(p);
                        if (split != null && split.retained() != null) {
                            if (!split.current(world.getBlockEntity(p))
                                    && !split.owner().exchangeRigid(world, split.retained(), split.cut()))
                                throw new IllegalStateException("Island rollback blocked at " + p);
                            continue;
                        }
                        if(current.filter(state::equals).isPresent())continue;
                        if(current.filter(BlockState::isAir).isEmpty()
                                || !(displaced.containsKey(p) ? CarvedBlock.restoreRigid(world,p,displaced.get(p).material(),displaced.get(p).cut())
                                                             : world.setBlockState(p,state,Block.FORCE_STATE))
                                ||access.readIfLoaded(p)
                                    .filter(state::equals).isEmpty()) {
                            restored=false;failure.addSuppressed(new IllegalStateException("Assembly rollback blocked at "+p));
                        }
                    }catch(RuntimeException rollback){restored=false;failure.addSuppressed(rollback);}
                }
            }finally{entity.discard();}
            if(restored)try {
                attempted.forEach(p->publishAssemblyCell(world,p,Blocks.AIR.getDefaultState(),original.get(p)));
            }catch(RuntimeException publication){failure.addSuppressed(publication);}
            throw failure;
        } finally {
            entity.materialTransfer = false;
        }
        original.forEach((p,state)->{
            var split = displaced.get(p);
            boolean retained = split != null && split.retained() != null;
            publishAssemblyCell(world,p,state,retained ? state : Blocks.AIR.getDefaultState());
        });
        return entity;
    }
    private static void publishAssemblyCell(ServerWorld world,BlockPos pos,BlockState before,BlockState after) {
        world.updateListeners(pos,before,after,Block.NOTIFY_ALL);
        world.updateNeighbors(pos,before.getBlock());
        world.getChunkManager().markForUpdate(pos);
        if (before == after) com.terminaldetector.drmd.world.store.SurfaceIngest.onCarvedChanged(world,pos);
        else com.terminaldetector.drmd.world.store.SurfaceIngest.onGroundChanged(world,pos);
    }
    /** Snap to the nearest of the donor's 24 proper cube rotations. No reflections. */
    public void disassemble() {
        if (!(getWorld() instanceof ServerWorld world)) return;
        if (!world.getServer().isOnThread() || isRemoved() || materialTransfer)
            throw new IllegalStateException("Body is unavailable for landing");
        materialTransfer = true;
        try { BodyLanding.land(this,world); }
        finally { materialTransfer = false; }
    }
    @Override public void tick() {
        // Entity.baseTick performs fluid scans over getBoundingBox(). That box is a render/
        // selection envelope, NOT a solid ship. Keep vanilla entity bookkeeping on its pivot
        // proxy; all hull collision and movement use the section geometry below.
        Box envelope=getBoundingBox();setBoundingBox(new Box(getPos(),getPos()).expand(.5));
        try{super.tick();}finally{setBoundingBox(envelope);}
        if (getWorld().isClient) { setBoundingBox(new Box(getPos(), getPos()).expand(radius));BodySpatialIndex.update(this); return; }
        var priorSupport=physicsTick==getWorld().getTime()-1 ? gravitySupport : null;
        gravitySupport=null;
        if (cells.isEmpty()) return;
        body.withPosition(massPosition()); previousRotation = body.rotation();
        previousPhysicsPosition=body.position();
        if(com.terminaldetector.drmd.world.contraption.boarding.BoardingRestore.waiting(this)) {
            physicsTick=Long.MIN_VALUE;body.clearAccumulators();controlCore.discardFrame();pendingTorque=new Vec3(0,0,0);publishPhysicsState();return;
        }
        reactors.tick(this,(ServerWorld)getWorld());
        controlCore.prepareMech(this);
        // Sky retains its existing subclass drive phase. Generic control queues forces only;
        // they are accumulated below AFTER the ordinary/joint rollback snapshot.
        if(controlCore.bound()&&!(this instanceof com.terminaldetector.drmd.world.mega.SkyUfoEntity))
            com.terminaldetector.drmd.world.mega.UfoControlSystem.driveBody(this);
        physicsTick=getWorld().getTime();simulatedPhysics=true;
        if(BodyJointRegistry.get((ServerWorld)getWorld()).activeBody(getUuid(),getWorld().getTime())) {
            Vec3 torque=pendingTorque;pendingTorque=new Vec3(0,0,0);BodyJointSystem.defer(this,torque);return;
        }
        BodyJointSystem.cancelDeferred(this);
        var world = (ServerWorld) getWorld();
        var impactActor = orbitalImpactActor == null ? null : world.getServer().getPlayerManager().getPlayer(orbitalImpactActor);
        OrbitalImpact terrainImpact = null;
        boolean expanded = com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world);
        var thrownBy = com.terminaldetector.drmd.physics.GravityImpact.pilot(this);
        if (thrownBy != null) terrainImpact = new OrbitalImpact(thrownBy);
        else if (expanded) {
            if (impactActor != null && impactActor.getWorld() == world) terrainImpact = new OrbitalImpact(impactActor);
            else if (orbitalImpactActor == null && naturalOrbitalDebris
                    && world.getGameRules().getBoolean(net.minecraft.world.GameRules.DO_MOB_GRIEFING)) {
                terrainImpact = new OrbitalImpact(this);
            }
        }
        // Substeps bound corner travel to about 0.15 blocks, including rotation. Inelastic contact.
        boolean balanceAllowed=gravityHull!=null && gravity && !orbitalConstruction && terrainImpact==null
                && !controlCore.bound() && getClass()==BlockBodyEntity.class;
        boolean rubbleContact = false;
        int steps=BodyStepBudget.steps(body,pendingTorque,radius,gravity || continuumOrbitalBody());
        double seconds = .05 / steps;
        if (release!=null && (release.ticks--<=0 || body.linearVelocity().dot(release.normal)<=0)) release=null;
        Vec3 externalTorque=pendingTorque;pendingTorque=new Vec3(0,0,0);
        for (int step = 0; step < steps; step++) {
            Vec3 before = body.position(); Quat rotation = body.rotation();
            Vec3 velocityBefore=body.linearVelocity(),momentumBefore=body.angularMomentum();
            Vec3 gravityAcceleration = gravityAcceleration(before);
            if (step==0 && expanded && balanceAllowed && orbitalImpactActor==null && !naturalOrbitalDebris
                    && body.mass()>=4 && velocityBefore.lengthSquared()>7.5*7.5
                    && gravityAcceleration.lengthSquared()>1e-9
                    && velocityBefore.dot(gravityAcceleration)>7.5*gravityAcceleration.length()
                    && !hasPassengers() && !hasVehicle()
                    && world.getGameRules().getBoolean(net.minecraft.world.GameRules.DO_MOB_GRIEFING)
                    && !FragmentCarry.held(getUuid()) && !com.terminaldetector.drmd.physics.GravyPhysics.held(getUuid())
                    && !BodyJointRegistry.get(world).containsBody(getUuid())) {
                terrainImpact = new OrbitalImpact(this,gravityAcceleration.normalized());
            }
            if (gravityAcceleration != NO_GRAVITY) body.applyForce(gravityAcceleration.scaled(body.mass()));
            accumulateOrbitalDrag(seconds);
            controlCore.accumulateForces(this);
            com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem.accumulateForces(this);
            // D6PhysicsBody clears force/torque after every integration step. Reapply the frame's
            // external torque to each collision substep so its total impulse remains torque*0.05,
            // independent of body speed/radius and therefore of the chosen substep count.
            body.applyTorque(externalTorque);
            if (balanceAllowed && steps==1 && priorSupport!=null
                    && priorSupport.unchanged(body,shapeRevision,gravityAcceleration)
                    && priorSupport.stillSupported(this)) {
                body.clearAccumulators();
                gravitySupport=priorSupport;
                if(supportedTicks<Integer.MAX_VALUE) supportedTicks++;
                return;
            }
            gravitySupport=null;
            body.step(seconds);
            // Constrain only the orientation. Integrated angular momentum is
            // retained, and every translation still checks loaded live terrain.
            if (release!=null) body.withRotation(rotation);
            boolean collision=blocked(terrainImpact);
            if (collision && release==null && !collisionUnavailable && naturalOrbitalDebris && body.angularVelocity().lengthSquared() > 1e-10) {
                // A spall can slide axially out of its socket before there is room for it to turn.
                // Keep the accepted centre only if the entire translated, unturned collider clears real terrain.
                var attemptedTurn = body.rotation();
                body.withRotation(rotation);
                collision = blocked();
                if (collision) body.withRotation(attemptedTurn);
            }
            if(collisionUnavailable) {
                // Unavailable terrain is not an impact. Pause with momentum intact; no
                // synchronous generation or fake collision may destroy a ship's velocity.
                body.withPosition(before).withRotation(rotation).withLinearVelocity(velocityBefore).withAngularMomentum(momentumBefore);
                physicsTick=Long.MIN_VALUE;controlCore.discardFrame();break;
            }
            if (collision && gravityAcceleration.y() < 0 && gravityAcceleration.x() == 0 && gravityAcceleration.z() == 0)
                rubbleContact = true;
            // A previous inelastic rollback can leave a tiny residual tilt.
            // Only try correcting a body that started this tick completely still.
            boolean rested=collision && balanceAllowed && steps==1 && release==null
                    && velocityBefore.lengthSquared()==0 && momentumBefore.lengthSquared()==0
                    && tryRestingOrientation(before,gravityAcceleration);
            if (collision && !rested && !gravityContacts(before,rotation,gravityAcceleration,balanceAllowed)) {
                body.withPosition(before).withRotation(rotation)
                    .withLinearVelocity(new Vec3(0,0,0)).withAngularMomentum(new Vec3(0,0,0));
                break;
            }
            if (release!=null) {
                release.remaining-=body.position().minus(before).dot(release.normal);
                if (release.remaining<=0) release=null;
            }
            if (!collisionUnavailable) recordReentryStep(seconds);
        }
        positionFromPhysics();
        if (terrainImpact != null && !collisionUnavailable) terrainImpact.apply(world, this);
        if (isRemoved()) return;
        finishReentryFrame();
        if (isRemoved()) return;
        rubbleRest = BodyLanding.restTicks(this, rubbleRest, rubbleContact && !collisionUnavailable && !materialTransfer);
        if (rubbleRest >= BodyLanding.REST_TICKS) {
            rubbleRest = 0;
            materialTransfer = true;
            try { BodyLanding.settle(this, world); }
            finally { materialTransfer = false; }
            if (isRemoved()) return;
        }
        Vec3 v = pure(surfaceVelocityAt(getPos())); setVelocity(v.x()/20, v.y()/20, v.z()/20);
        setBoundingBox(new Box(getPos(), getPos()).expand(radius));
        dataTracker.set(POSE, pose()); velocityModified = true;
    }

    /** Joint-island phase: force integration, shared constraints, then terrain-checked pose. */
    public void integrateJointForces(double seconds,Vec3 torque) {
        Vec3 gravityAcceleration = gravityAcceleration(body.position());
        if (gravityAcceleration != NO_GRAVITY) body.applyForce(gravityAcceleration.scaled(body.mass()));
        accumulateOrbitalDrag(seconds);
        controlCore.accumulateForces(this);
        com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem.accumulateForces(this);
        body.applyTorque(torque);
        body.integrateForces(seconds);
        body.limitMotion();
    }
    private long windTick = Long.MIN_VALUE;
    private Vec3 windVelocity = NO_GRAVITY;

    private void accumulateOrbitalDrag(double seconds) {
        if (!continuumOrbitalBody() || cellBounds.isEmpty()) return;
        var position = body.position();
        double density = AtmosphereColumn.sampleContinuum(getWorld(), position.x(), position.y(), position.z()).density();
        if (density <= 0) return;
        if (windTick != getWorld().getTime()) {
            windTick = getWorld().getTime();
            var flow = com.terminaldetector.drmd.world.atmosphere.RegionalWeather.sample(getWorld(), minecraft(position)).wind();
            windVelocity = flow == Vec3d.ZERO ? NO_GRAVITY : pure(flow);
        }
        if (windVelocity != NO_GRAVITY)
            BlockBodyAirDrag.accumulate(body, orbitalHull(), density, seconds, windVelocity);
        else if (body.linearVelocity().lengthSquared() > 1e-18)
            BlockBodyAirDrag.accumulate(body, orbitalHull(), density, seconds);
    }

    private OrbitalHull orbitalHull() {
        if (orbitalHull == null) orbitalHull = new OrbitalHull(cellBounds.keySet(), centre);
        return orbitalHull;
    }

    /** Called after a successful loaded-only step. A retried or rolled-back step contributes nothing. */
    void recordReentryStep(double seconds) {
        if (!continuumOrbitalBody()) return;
        var velocity = body.linearVelocity();
        boolean spinning = body.angularMomentum().lengthSquared() > 0;
        boolean moving = spinning || OrbitalReentryThermal.canHeat(velocity.lengthSquared());
        double density = moving && !cellBounds.isEmpty()
                ? AtmosphereColumn.sampleContinuum(getWorld(), body.position().x(), body.position().y(), body.position().z()).density() : 0;
        double exposure = 0;
        if (density > 0) {
            var inverse = body.rotation().inverse();
            var local = inverse.rotate(velocity);
            var spin = spinning ? inverse.rotate(body.angularVelocity()) : NO_GRAVITY;
            double speed = spinning ? orbitalHull().thermalSpeed(local, spin) : velocity.length();
            exposure = OrbitalReentryThermal.exposureAtDensity(density, speed);
            // Keep both velocities in the axes at the hottest accepted pose. A later
            // substep can turn the hull before the frame is allowed to edit its grid.
            if (exposure > peakThermalExposure) {
                peakThermalExposure = exposure;
                thermalAirflow = local;
                thermalSpin = spin;
            }
        }
        if (exposure == 0 && acceptedThermalSeconds == 0 && orbitalThermal.equals(OrbitalReentryThermal.COLD)) return;
        acceptedThermalSeconds += seconds;
        acceptedThermalExposure += exposure * seconds;
    }

    /** A single edit admission after the frame, outside the terrain and joint rollback windows. */
    void finishReentryFrame() {
        if (acceptedThermalSeconds <= 0) return;
        int previousGlow = trackedReentryHeat();
        long previousShape = shapeRevision;
        orbitalThermal = OrbitalReentryThermal.advance(orbitalThermal,
                acceptedThermalExposure / acceptedThermalSeconds, acceptedThermalSeconds);
        acceptedThermalSeconds = 0;
        acceptedThermalExposure = 0;
        if (peakThermalExposure > 0 && orbitalThermal.wear() >= .05 && !isRemoved()
                && getWorld() instanceof ServerWorld world && OrbitalReentryThermal.tryMaterialUpdate(world)) {
            var target = thermalSurface();
            if (target != null) {
                double wear = Math.min(OrbitalReentryThermal.MAX_WEAR_PER_FRAME, orbitalThermal.wear());
                if (damageLocalMaterial(Map.of(target, wear))) orbitalThermal = orbitalThermal.spend(wear);
            }
        }
        peakThermalExposure = 0;
        thermalAirflow = thermalSpin = NO_GRAVITY;
        if (isRemoved()) return;
        if (shapeRevision != previousShape) publishJointPose();
        else if (trackedReentryHeat() != previousGlow) dataTracker.set(POSE, pose());
    }

    private int trackedReentryHeat() {
        return (int) Math.round(orbitalThermal.heat() * 32);
    }

    private BlockPos thermalSurface() {
        int size = visibleCells.size();
        if (size == 0) return null;
        int start = thermalSurfaceCursor % size;
        int count = Math.min(size, 24);
        var hull = orbitalHull();
        int best = -1;
        double bestSpeedSquared = 0;
        for (int i = 0; i < count; i++) {
            int index = (start + i) % size;
            var cell = visibleCells.get(index);
            var velocity = hull.cellVelocity(cell.pos(), thermalAirflow, thermalSpin);
            double speedSquared = velocity.lengthSquared();
            if (speedSquared <= bestSpeedSquared || !OrbitalReentryThermal.canHeat(speedSquared)) continue;
            var face = Direction.getFacing(velocity.x(), velocity.y(), velocity.z());
            if (hull.exposed(cell.pos(), face) && visibleFace(cell.pos(), face)
                    && Double.isFinite(materialStrength(cell.pos()))) {
                best = index;
                bestSpeedSquared = speedSquared;
                if (thermalSpin == NO_GRAVITY) break;
            }
        }
        if (best >= 0) {
            // Transform eight corners and check loaded cubes only for the winning cell.
            // If unavailable, keep the wear and let the cursor try another region next tick.
            var target = visibleCells.get(best);
            if (collisionRegionAvailable(box(target))) {
                thermalSurfaceCursor = best;
                return target.pos();
            }
            thermalSurfaceCursor = (best + 1) % size;
            return null;
        }
        thermalSurfaceCursor = (start + count) % size;
        return null;
    }
    public boolean integrateJointPose(double seconds,D6PhysicsBody.Snapshot before) {
        body.integrateSolvedPose(seconds);boolean collision=blocked();if(collisionUnavailable)return false;
        if(collision&&!gravityContacts(before.position(),before.rotation(),gravityAcceleration(before.position())))
            body.withPosition(before.position()).withRotation(before.rotation()).withLinearVelocity(new Vec3(0,0,0)).withAngularMomentum(new Vec3(0,0,0));
        return true;
    }
    public void restoreJointStep(D6PhysicsBody.Snapshot snapshot){body.restore(snapshot);publishJointPose();}
    public void pauseJointMotion(){physicsTick=Long.MIN_VALUE;body.clearAccumulators();controlCore.discardFrame();publishJointPose();}
    public void publishJointPose() {
        positionFromPhysics();var v=pure(surfaceVelocityAt(getPos()));setVelocity(v.x()/20,v.y()/20,v.z()/20);
        setBoundingBox(new Box(getPos(),getPos()).expand(radius));publishPhysicsState();
    }

    private boolean continuumOrbitalBody() {
        return orbitalConstruction && ContinuumAltitudeProfile.applies(getWorld());
    }

    /** Authored orbital bodies follow Continuum and nearby fields, including after a gravity throw. */
    private Vec3 gravityAcceleration(Vec3 position) {
        boolean orbital = continuumOrbitalBody();
        if (!orbital && !gravity) return NO_GRAVITY;
        double scale = orbital ? FlightEnvironment.ambientGravity(getWorld(), minecraft(position)) : 1;
        var field = GravityFields.sample(getWorld(), orbital ? minecraft(position) : getPos());
        if (field != null && field.strength() >= .05f && field.downDir().lengthSquared() >= 1e-10) {
            if (orbital) scale = Math.max(scale, Math.min(1, field.strength()));
            return pure(field.downDir().normalize()).scaled(GRAVITY_ACCELERATION * scale);
        }
        if (position.y() >= com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile.MOON_APPROACH_START
                && MoonGravity.inFlightZone(getWorld(), minecraft(position))) {
            return pure(MoonGravity.relativePull(getWorld(), minecraft(position))).scaled(GRAVITY_ACCELERATION);
        }
        if (PlanetScale.of(getWorld()) != null) {
            var pull = FlightEnvironment.ambientPull(getWorld(), minecraft(position));
            return pull.lengthSquared()==0 ? NO_GRAVITY : pure(pull).scaled(GRAVITY_ACCELERATION);
        }
        return scale > 0 ? WORLD_DOWN.scaled(GRAVITY_ACCELERATION * scale) : NO_GRAVITY;
    }

    private List<Vec3> surfaceCorners(Cell cell,Vec3 position,Quat rotation) {
        var result=new ArrayList<Vec3>(8);
        var mesh=surface(cell);
        for(int x=0;x<=1;x++)for(int y=0;y<=1;y++)for(int z=0;z<=1;z++) {
            var p=mesh==null?new HybridMesh.Point(x,y,z):mesh.vertex(x*4,y*4,z*4);
            result.add(rotation.rotate(new Vec3(cell.pos.getX()+p.x(),cell.pos.getY()+p.y(),cell.pos.getZ()+p.z()).minus(centre)).plus(position));
        }
        return result;
    }
    /** Support contacts and SAT must use the same conservative physical primitive. */
    private List<Vec3> corners(BodyBounds bounds,Vec3 position,Quat rotation) {
        var result=new ArrayList<Vec3>(8);
        for(double x:new double[]{bounds.min().x(),bounds.max().x()})
            for(double y:new double[]{bounds.min().y(),bounds.max().y()})
                for(double z:new double[]{bounds.min().z(),bounds.max().z()})
                    result.add(rotation.rotate(new Vec3(x,y,z).minus(centre)).plus(position));
        return result;
    }
    // A compact tower touching a floor needs no terrain queries for its upper storeys.
    // Use the highest possible contact plane in the signed world support direction.
    // Sparse volumes or unloaded corners retain the per-cell path without loading chunks.
    private double supportPlane(int axis,double sign) {
        if(gravityHull==null || cells.size()<256)return Double.POSITIVE_INFINITY;
        Box broad=minecraft(OrientedBox.local(gravityHull,body.position(),centre,body.rotation()).bounds()).expand(1e-6);
        double volume=broad.getLengthX()*broad.getLengthY()*broad.getLengthZ();
        if(volume>Math.min(65536,8*cells.size())||!collisionRegionAvailable(broad))return Double.POSITIVE_INFINITY;
        return SupportEnvelope.upperBound(getWorld(),this,broad,axis,sign);
    }

    /** Read the owner reported by vanilla's collision iterator, not the voxel
     * under a projected corner. A fence can extend outside its cell. Only the
     * last full XYZ cube is held, and only for this contact solve. */
    private final class TerrainContact implements java.util.function.BiFunction<BlockPos.Mutable,VoxelShape,VoxelShape> {
        private D6ChunkPos cube;
        private net.minecraft.world.chunk.WorldChunk column;
        RigidMaterial material;

        @Override public VoxelShape apply(BlockPos.Mutable at, VoxelShape shape) {
            int x=at.getX()>>4, y=at.getY()>>4, z=at.getZ()>>4;
            if(cube==null || cube.x()!=x || cube.y()!=y || cube.z()!=z) {
                cube=new D6ChunkPos(x,y,z);
                column=com.terminaldetector.drmd.world.access.CubicAvailability.fullColumnAt(getWorld(),cube);
            }
            material=RigidMaterial.DEFAULT;
            if(column!=null) {
                var state=column.getBlockState(at);
                if(state.getBlock() instanceof CarvedBlock
                        && column.getBlockEntity(at,net.minecraft.world.chunk.WorldChunk.CreationType.CHECK)
                                instanceof CarvedBlockEntity cut) state=cut.source();
                material=CarvedBlock.materialProfile(state);
            }
            return shape;
        }
    }

    /**
     * The local-gravity floor may be a world floor, wall or ceiling. Resolve against the cardinal
     * face most aligned with local UP, transfer point impulses there and keep tangential motion.
     */
    private boolean gravityContacts(Vec3 before,Quat previous,Vec3 acceleration) {
        return gravityContacts(before,previous,acceleration,false);
    }
    private boolean tryRestingOrientation(Vec3 before,Vec3 acceleration) {
        var candidate=GravitySupport.restCandidate(body,acceleration,dominantAxis(acceleration),radius);
        if (candidate==null) return false;
        var attempted=body.position();
        var original=body.rotation();
        body.withRotation(candidate);
        if (gravityContacts(before,candidate,acceleration,true,true)) return true;
        // No new support, an obstructed edge or an unavailable neighbouring cube.
        // Restore the exact attempted pose for the ordinary oriented contact solve.
        body.withPosition(attempted).withRotation(original);
        collisionUnavailable=false;
        return false;
    }

    private boolean gravityContacts(Vec3 before,Quat previous,Vec3 acceleration,boolean balanceAllowed) {
        return gravityContacts(before,previous,acceleration,balanceAllowed,false);
    }

    private boolean gravityContacts(Vec3 before,Quat previous,Vec3 acceleration,boolean balanceAllowed,boolean proofOnly) {
        double gravityMagnitude = acceleration.length();
        if (gravityMagnitude == 0) return false;
        Vec3 up = acceleration.scaled(-1 / gravityMagnitude);
        int axis=dominantAxis(up);double sign=component(up,axis)>=0?1:-1;
        Vec3 normal=axisVector(axis,sign);
        record FloorContact(Vec3 point, Vec3 normal, RigidMaterial moving, RigidMaterial fixed) {}
        List<FloorContact> contacts=new ArrayList<>();double lift=0;
        double plane=supportPlane(axis,sign);
        if(plane==Double.NEGATIVE_INFINITY)return false;
        var floor=new TerrainContact();
        boolean bounded=Double.isFinite(plane);
        boolean aligned = GravitySupport.aligned(body.rotation());
        GravitySupport support=balanceAllowed && (bounded || cells.size()<256) && GravitySupport.normalLanding(body,acceleration,axis)
                ? new GravitySupport(body.position(),body.rotation(),shapeRevision,acceleration,axis,sign) : null;
        // Balanced axial landings need four witnesses, not four solver points per
        // patch. Only a failed balance proof requires the full constraint pass.
        if (proofOnly && support==null) return false;
        boolean proveBalance=support!=null && (proofOnly || cells.size()>=256);
        Vec3 localNormal=body.rotation().inverse().rotate(normal);
        double localPlane=plane-normal.dot(body.position())+localNormal.dot(centre)+1e-6;
        Vec3 oldNormal=previous.inverse().rotate(normal);
        double oldOrigin=normal.dot(before)-oldNormal.dot(centre);
        // Resolve the same convex pieces as SAT. A block envelope alone can bridge a cut-out.
        for(var cell:cells) {
            var parts=localParts(cell.pos());
            int count=parts==null?1:parts.size();
            for(int i=0;i<count;i++) {
                var local=parts==null?cellBounds.get(cell.pos()):parts.get(i);
                if(bounded&&local.nearestProjection(localNormal)>localPlane)continue;
                var oriented=OrientedBox.local(local,body.position(),centre,body.rotation());
                Box bounds=minecraft(oriented.bounds());
                if(!bounded&&!collisionRegionAvailable(bounds))return false;
                double previousNear=sign*(oldOrigin+local.nearestProjection(oldNormal));
                var shapes=new BlockCollisionSpliterator<>(getWorld(),this,bounds.contract(1e-6),false,floor);
                while(shapes.hasNext()) for(var obstacle:shapes.next().getBoundingBoxes()) {
                    if(!bounds.intersects(obstacle))continue;
                    var material=CarvedBlock.materialProfile(cell.state());
                    if (!aligned) {
                        // A corner of an enclosing box can lie on a stair while the
                        // rotated fragment is wholly outside it. Clip the actual
                        // common face/edge and project the correction onto local up.
                        var fixed=OrientedBox.axisAligned(bounds(obstacle));
                        var patch=BoxContactManifold.contacts(oriented,fixed,0);
                        if (patch.isEmpty()) continue;
                        double alignment=patch.getFirst().normal().dot(normal);
                        if (alignment<.5) return false;
                        for (var hit:patch) {
                            double distance=hit.penetration()/alignment;
                            if (distance>.2) return false;
                            lift=Math.max(lift,distance);
                            contacts.add(new FloorContact(hit.point(),hit.normal(),material,floor.material));
                        }
                        continue;
                    }
                    double surface=sign>0?boxMax(obstacle,axis):boxMin(obstacle,axis);
                    double currentNear=sign>0?boxMin(bounds,axis):boxMax(bounds,axis);
                    double penetration=sign>0?surface-currentNear:currentNear-surface;
                    // A side impact or a body already deep inside terrain is not a gravity support.
                    if((sign>0 && previousNear<surface-.06)||(sign<0 && previousNear>surface+.06)
                        || penetration<0 || penetration>.2)return false;
                    lift=Math.max(lift,penetration);
                    if(support!=null) {
                        // Bouncing material must first go through the ordinary restitution solve.
                        if(Math.abs(component(body.linearVelocity(),axis))>1
                                && material.restitutionAgainst(floor.material)>0)
                            support=null;
                        else if(!cell.state().isOf(Blocks.LEVER))
                            support.contact(bounds,obstacle,penetration);
                    }
                    if (proveBalance) continue;
                    // A small flat chip on a matching crest can cycle between opposite
                    // corners forever. Start with the zero-torque reaction through its COM
                    // when the actual lower face spans the centre. No support over holes.
                    if (cells.size()==1 && cell.cut()!=null && count==1 && contacts.isEmpty()
                            && insideTangents(body.position(),obstacle,axis)
                            && Math.abs(component(localNormal,dominantAxis(localNormal))) >= 1-1e-12) {
                        contacts.add(new FloorContact(withComponent(body.position(),axis,surface),normal,
                                material,floor.material));
                    }
                    // Clip the supporting rectangle even when a narrow post lies
                    // entirely inside a wide slab and no slab corner touches it.
                    int u=(axis+1)%3,v=(axis+2)%3;
                    double u0=Math.max(boxMin(bounds,u),boxMin(obstacle,u)),u1=Math.min(boxMax(bounds,u),boxMax(obstacle,u));
                    double v0=Math.max(boxMin(bounds,v),boxMin(obstacle,v)),v1=Math.min(boxMax(bounds,v),boxMax(obstacle,v));
                    for (int corner=0;corner<4;corner++) {
                        double a=(corner&1)==0?u0:u1,b=(corner&2)==0?v0:v1;
                        var point=axis==0?new Vec3(surface,a,b):axis==1?new Vec3(b,surface,a):new Vec3(a,b,surface);
                        contacts.add(new FloorContact(point, normal, material, floor.material));
                    }
                }
            }
        }
        boolean balanced=support!=null && support.balanced(lift);
        if(proofOnly && !balanced)return false;
        if(proveBalance && !balanced)return gravityContacts(before,previous,acceleration,false);
        if((contacts.isEmpty() && !balanced) || lift>.2)return false;
        body.withPosition(body.position().plus(normal.scaled(Math.max(0,lift)+1e-6)));
        if(balanced) {
            // Pure axial inelastic impact, with a positive normal reaction available on
            // all sides of the COM. The total impulse through the COM has zero torque.
            if(blocked())return false;
            body.withLinearVelocity(NO_GRAVITY);
            support.settle(body.position(),minecraft(OrientedBox.local(gravityHull,body.position(),centre,body.rotation()).bounds()).expand(1e-5));
            gravitySupport=support;
            supportedTicks=0;
            return true;
        }
        // The same two-sided constraint will serve moving supports. Terrain is one immovable
        // participant, never one RigidBody per block; keep accumulated impulses within this step.
        var terrain=new D6PhysicsBody();
        // Both owners were sampled once per patch, outside the impulse iterations.
        var constraints=contacts.stream().map(c -> new BodyContactConstraint(body,terrain,c.point(),c.normal(),
                c.moving().frictionAgainst(c.fixed()),
                c.moving().restitutionAgainst(c.fixed()))).toList();
        for(int pass=0;pass<4;pass++)for(var contact:constraints)contact.solve();
        return !blocked();
    }
    private static int dominantAxis(Vec3 v) {
        double ax=Math.abs(v.x()),ay=Math.abs(v.y()),az=Math.abs(v.z());
        return ax>=ay&&ax>=az?0:ay>=az?1:2;
    }
    private static Vec3 axisVector(int axis,double value) {
        return axis==0?new Vec3(value,0,0):axis==1?new Vec3(0,value,0):new Vec3(0,0,value);
    }
    private static double component(Vec3 v,int axis) {return axis==0?v.x():axis==1?v.y():v.z();}
    private static Vec3 withComponent(Vec3 v,int axis,double value) {
        return axis==0?new Vec3(value,v.y(),v.z()):axis==1?new Vec3(v.x(),value,v.z()):new Vec3(v.x(),v.y(),value);
    }
    private static double boxMin(Box b,int axis) {return axis==0?b.minX:axis==1?b.minY:b.minZ;}
    private static double boxMax(Box b,int axis) {return axis==0?b.maxX:axis==1?b.maxY:b.maxZ;}
    private static boolean insideTangents(Vec3 p,Box b,int axis) {
        return (axis==0||(p.x()>=b.minX-1e-6&&p.x()<=b.maxX+1e-6))
            && (axis==1||(p.y()>=b.minY-1e-6&&p.y()<=b.maxY+1e-6))
            && (axis==2||(p.z()>=b.minZ-1e-6&&p.z()<=b.maxZ+1e-6));
    }
    public Vec3d worldToLocal(Vec3d point) {
        return minecraft(body.rotation().inverse().rotate(pure(point).minus(massPosition())).plus(centre));
    }
    public Vec3d localToWorld(Vec3d point) {
        return minecraft(body.rotation().rotate(pure(point).minus(centre)).plus(massPosition()));
    }
    /** World units per second, including angular velocity about the body's actual COM. */
    public Vec3d surfaceVelocityAt(Vec3d point) {return minecraft(body.velocityAtPoint(pure(point).minus(massPosition())));}
    /** BVH stays in local space; holes in the hull never become solid broadphase volume. */
    public Optional<CompoundCollider.RayHit> raycastLocal(Vec3d start,Vec3d end) {
        return collider.raycast(pure(worldToLocal(start)),pure(worldToLocal(end)));
    }
    public Optional<Vec3d> raycast(Vec3d start,Vec3d end) {
        return raycastLocal(start,end).map(hit->localToWorld(minecraft(hit.point())));
    }
    /** Server-owned partial damage belongs to local material, never world block coordinates. */
    private final Map<BlockPos,Double> materialDamage = new HashMap<>();
    public double materialDamage(BlockPos pos){return materialDamage.getOrDefault(pos,0.);}
    /** Repair existing partial material damage only. No insertion, topology, mass,
     * collider, pose or velocity update belongs to this server-owned operation. */
    public boolean repairLocalMaterial(BlockPos pos) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||isRemoved()
            ||pos==null||!validLocal(pos)||BodySpatialIndex.find(world,getId()).orElse(null)!=this)return false;
        var state=getLocalBlock(pos);double damage=materialDamage(pos);
        if(state.isAir()||!Double.isFinite(damage)||damage<=0||!collisionRegionAvailable(box(new Cell(pos,state))))return false;
        return materialDamage.remove(pos)!=null;
    }
    private double materialStrength(BlockPos pos) {
        // Supported inert materials have position-independent hardness. Never query world state
        // at a local-grid coordinate: the ship may be rotated or outside vanilla world height.
        float hardness=getLocalBlock(pos).getHardness(net.minecraft.world.EmptyBlockView.INSTANCE,pos);
        var cut=localCut(pos);
        double fraction=cut==null?1:Long.bitCount(cut.mask())/64.0;
        return hardness<0?Double.POSITIVE_INFINITY:Math.max(4,hardness*12.)*fraction;
    }
    @Override public void weaponHit(Vec3d impact,Vec3d incoming,float damage) {
        if(!(getWorld() instanceof ServerWorld)||!Float.isFinite(damage)||damage<=0
            ||!Double.isFinite(impact.lengthSquared())||!Double.isFinite(incoming.lengthSquared())||incoming.lengthSquared()<1e-12)return;
        PhysicsTarget.super.weaponHit(impact,incoming,damage);
        var direction=incoming.normalize();
        var hit=new BlockBodyWorldAccess(this).raycastBlockBody(impact.subtract(direction.multiply(.001)),impact.add(direction.multiply(.001)));
        hit.ifPresent(h->damageLocalMaterial(Map.of(h.localBlock(),(double)damage)));
    }
    @Override public void weaponBlast(Vec3d origin,float damage,double radius) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||isRemoved()||materialTransfer
            ||!Float.isFinite(damage)||damage<=0||!Double.isFinite(radius)||radius<=0
            ||!Double.isFinite(origin.lengthSquared()))return;
        Vec3d local=worldToLocal(origin);Vec3 a=new Vec3(local.x-radius,local.y-radius,local.z-radius),b=new Vec3(local.x+radius,local.y+radius,local.z+radius);
        var loads=new HashMap<BlockPos,Double>();Vec3d closest=null;double nearest=radius;
        for(var pos:localCollisionCandidates(new BodyBounds(a,b))) {
            // Exact sphere/unit-box distance in the rotated grid, not distance to the hull COM.
            var point=new Vec3d(MathHelper.clamp(local.x,pos.getX(),pos.getX()+1),MathHelper.clamp(local.y,pos.getY(),pos.getY()+1),MathHelper.clamp(local.z,pos.getZ(),pos.getZ()+1));
            double distance=point.distanceTo(local);if(distance>=radius)continue;
            loads.put(pos,(double)damage*(1-distance/radius));
            if(closest==null||distance<nearest){nearest=distance;closest=localToWorld(point);}
        }
        if(closest==null)return;
        Vec3d direction=closest.subtract(origin);if(direction.lengthSquared()<1e-8)direction=physicsCentre().subtract(origin);
        if(direction.lengthSquared()<1e-8)direction=new Vec3d(0,1,0);
        applyPhysicsImpulse(closest,direction.normalize().multiply(Math.min(80,damage*(1-nearest/radius)*.15)));
        damageLocalMaterial(loads,origin);
    }
    /** One blast performs one atomic topology/mass/collider edit; no item entity per lost cell. */
    private boolean damageLocalMaterial(Map<BlockPos,Double> loads) {
        return damageLocalMaterial(loads,null);
    }
    private boolean damageLocalMaterial(Map<BlockPos,Double> loads,Vec3d blastOrigin) {
        var next=new HashMap<BlockPos,Double>();var edits=new HashMap<BlockPos,BlockState>();
        for(var load:loads.entrySet()) {
            var pos=load.getKey();if(getLocalBlock(pos).isAir()||!Double.isFinite(load.getValue())||load.getValue()<=0)continue;
            double total=materialDamage(pos)+load.getValue();
            if(total>=materialStrength(pos))edits.put(pos,Blocks.AIR.getDefaultState());else next.put(pos,total);
        }
        // A refused fragment/speed admission cannot partially consume material damage either.
        if(edits.isEmpty()){materialDamage.putAll(next);return !next.isEmpty();}
        var before=new HashMap<>(materialDamage);materialDamage.putAll(next);
        try {
            if(!setLocalBlocks(edits,blastOrigin)){materialDamage.clear();materialDamage.putAll(before);return false;}
        }catch(RuntimeException failure){materialDamage.clear();materialDamage.putAll(before);throw failure;}
        return true;
    }
    @Override public Optional<PhysicsTarget.ProjectileHit> physicsProjectileRaycast(Vec3d start,Vec3d end) {
        return boardingMotion().traceProjectile(pure(start),pure(end)).map(h->new PhysicsTarget.ProjectileHit(minecraft(h.worldPoint()),localToWorld(minecraft(h.localPoint()))));
    }
    @Override public Optional<Vec3d> physicsRaycast(Vec3d start,Vec3d end) {return raycast(start,end);}
    @Override public void applyPhysicsImpulse(Vec3d impact,Vec3d impulse) {
        if(getWorld().isClient || !Double.isFinite(impact.lengthSquared()) || !Double.isFinite(impulse.lengthSquared()))return;
        body.applyImpulse(pure(impulse),pure(impact).minus(massPosition()));
        dataTracker.set(POSE,pose());velocityModified=true;
    }
    @Override public Vec3d physicsCentre(){return minecraft(massPosition());}
    @Override public Vec3d physicsAimPoint(){return localToWorld(minecraft(localAim));}
    @Override public Vec3d physicsVelocity() {
        Vec3 velocity=body.linearVelocity();return new Vec3d(velocity.x(),velocity.y(),velocity.z());
    }
    @Override public double physicsMass() {return body.mass();}
    @Override public Optional<Vec3d> physicsLongAxis() {
        Vec3 axis=body.rotation().rotate(longAxis);
        return Optional.of(new Vec3d(axis.x(),axis.y(),axis.z()));
    }
    @Override public Vec3d physicsAngularVelocity() {
        Vec3 velocity=body.angularVelocity();return new Vec3d(velocity.x(),velocity.y(),velocity.z());
    }
    @Override public void applyPhysicsTorque(Vec3d torque) {
        if(getWorld().isClient || !Double.isFinite(torque.lengthSquared()))return;
        pendingTorque=pendingTorque.plus(pure(torque));velocityModified=true;
    }
    @Override public void enablePhysicsGravity() {setPhysicsGravity(true);}
    public void weaponImpulse(Vec3d impact,Vec3d direction,float damage) {
        if(getWorld().isClient || !Float.isFinite(damage) || damage<=0 || !Double.isFinite(direction.lengthSquared()))return;
        applyPhysicsImpulse(impact,direction.normalize().multiply(Math.min(80,damage*.15)));
    }
    /** World shape boxes are candidates. Only an actual oriented overlap blocks the body. */
    private boolean blocked() {
        return blocked(null);
    }

    private boolean blocked(OrbitalImpact impact) {
        collisionUnavailable=false;
        Quat inverse=body.rotation().inverse();
        boolean capture = impact != null && !impact.pending();
        TerrainOverlapProbe probe = null;
        net.minecraft.util.shape.VoxelShapes.BoxConsumer visitor = null;
        // Visit occupied section envelopes rather than the entire (possibly mostly empty)
        // ship AABB. A long sparse hull must not scan millions of intervening world blocks.
        for(var section:release==null ? colliderSections.values() : release.socket) {
            var localBounds=section.bounds().orElseThrow();
            Box broad=minecraft(OrientedBox.local(localBounds,body.position(),centre,body.rotation()).bounds());
            if(!collisionRegionAvailable(broad)){collisionUnavailable=true;return true;}
            Box check = broad.contract(1e-6);
            Iterable<VoxelShape> shapes = capture || release!=null
                    ? () -> new BlockCollisionSpliterator<>(getWorld(), this, check, false, (pos, shape) -> {
                        if (capture) impact.candidate.set(pos);
                        // The socket and the sliding slab must share the same cut.
                        // Hybrid smoothing of a concave rim can protrude into an
                        // already transferred voxel. Keep every occupied rock cell
                        // solid, including any freshly placed obstacle. Carved
                        // cells and machinery retain their actual collision shapes.
                        if (release!=null) {
                            var state=getWorld().getBlockState(pos);
                            if (state.isOf(Blocks.STONE) || state.isOf(Blocks.TUFF) || state.isOf(Blocks.BASALT))
                                return net.minecraft.util.shape.VoxelShapes.fullCube().offset(pos.getX(),pos.getY(),pos.getZ());
                        }
                        return shape;
                    })
                    : getWorld().getBlockCollisions(this, check);
            boolean bound = false;
            for (var shape : shapes) {
                if (!bound) {
                    if (probe==null) {
                        probe=new TerrainOverlapProbe(inverse,body.position(),centre);
                        visitor=probe::visit;
                    }
                    probe.section(section);
                    bound=true;
                }
                shape.forEachBox(visitor);
                if (!probe.hit()) continue;
                if (capture) {
                    var normal = body.rotation().rotate(probe.normal());
                    var occupied = OrientedBox.local(probe.solid(),body.position(),centre,body.rotation());
                    var point = OrientedBox.axisAligned(probe.world()).closestPoint(occupied.supportCentre(normal.scaled(-1)));
                    var velocity = body.linearVelocity().plus(body.angularVelocity().cross(point.minus(body.position())));
                    impact.capture(point, normal, velocity);
                }
                return true;
            }
        }
        return false;
    }
    public boolean collisionRegionAvailable(Box box) {
        if(box.minY<getWorld().getBottomY() || box.maxY>getWorld().getTopY()
            || !getWorld().getWorldBorder().contains(box))return false;
        int x0=MathHelper.floor(box.minX-1)>>4,x1=MathHelper.floor(box.maxX+1)>>4;
        int y0=MathHelper.floor(box.minY-1)>>4,y1=MathHelper.floor(box.maxY+1)>>4;
        int z0=MathHelper.floor(box.minZ-1)>>4,z1=MathHelper.floor(box.maxZ+1)>>4;
        if((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>216)return false;
        var access=com.terminaldetector.drmd.world.access.WorldAccess.of(getWorld());
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)
            if(com.terminaldetector.drmd.world.access.CubicAvailability.withinHeight(getWorld(),new D6ChunkPos(x,y,z))
                && !access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
        return true;
    }
    private static BodyBounds bounds(Box b){return new BodyBounds(new Vec3(b.minX,b.minY,b.minZ),new Vec3(b.maxX,b.maxY,b.maxZ));}
    private static Box minecraft(BodyBounds b){return new Box(b.min().x(),b.min().y(),b.min().z(),b.max().x(),b.max().y(),b.max().z());}
    private static Vec3d minecraft(Vec3 v){return new Vec3d(v.x(),v.y(),v.z());}
    private Box box(Cell cell) {
        double minX=Double.POSITIVE_INFINITY,minY=minX,minZ=minX,maxX=-minX,maxY=-minX,maxZ=-minX;
        for (Vec3 p:corners(cellBounds.get(cell.pos()),body.position(),body.rotation())) {
            minX=Math.min(minX,p.x());minY=Math.min(minY,p.y());minZ=Math.min(minZ,p.z());
            maxX=Math.max(maxX,p.x());maxY=Math.max(maxY,p.y());maxZ=Math.max(maxZ,p.z());
        }
        return new Box(minX,minY,minZ,maxX,maxY,maxZ);
    }
    public boolean canCrossPortal(D6PortalTransform transform, Vec3 exit) {
        Vec3 previous = body.position(); Quat rotation = body.rotation();
        try {
            Quat turned=transform.transformOrientation(rotation);
            body.withPosition(exit.plus(turned.rotate(centre.minus(pivot)))).withRotation(turned);
            return !blocked();
        } finally { body.withPosition(previous).withRotation(rotation); }
    }
    /** Non-consuming normal tracker snapshot; normal entity tracking still owns dirty admission. */
    public List<DataTracker.SerializedEntry<?>> portalTrackedPose(){return List.of(DataTracker.SerializedEntry.of(POSE,dataTracker.get(POSE)));}
    public void crossPortal(D6PortalTransform transform) {
        body.withPosition(massPosition()); transform.apply(body, null);
        pendingTorque=transform.transformVelocity(pendingTorque);
        // Portal discontinuities are not straight trajectories through intervening terrain.
        previousPhysicsPosition=body.position();previousRotation=body.rotation();
        positionFromPhysics();portalEpoch=Math.incrementExact(portalEpoch);dataTracker.set(POSE,pose());
    }
    /** A portal's POSE carries its authoritative entity pivot; never interpolate the world gap. */
    private void snapPortalDisplay(Vec3 origin){
        setPosition(origin.x(),origin.y(),origin.z());
        prevX=lastRenderX=origin.x();prevY=lastRenderY=origin.y();prevZ=lastRenderZ=origin.z();
        previousPhysicsPosition=massPosition();previousRotation=body.rotation();
        setBoundingBox(new Box(getPos(),getPos()).expand(radius));BodySpatialIndex.update(this);
    }
    @Override public void updateTrackedPositionAndAngles(double x,double y,double z,float yaw,float pitch,int interpolationSteps){
        if(getWorld().isClient&&displayRotation.receivePosition(new Vec3(x,y,z))==BodyPortalDisplay.PositionAction.ALREADY_AT_WARP_DESTINATION){setYaw(yaw);setPitch(pitch);return;}
        super.updateTrackedPositionAndAngles(x,y,z,yaw,pitch,interpolationSteps);
    }
    @Override public boolean canHit() { return true; }
    private static Vec3 pure(Vec3d v) { return new Vec3(v.x,v.y,v.z); }
}
