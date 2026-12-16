package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import java.util.List;

/** Material/shape adapter shared by server collision and chunk-worker meshing. */
public final class HybridTerrain {
    private HybridTerrain() {}
    static final HybridMesh.Block DYNAMIC_ANCHOR = new HybridMesh.Block(0,false,true,false);
    // Geometry of intact natural material depends on three small classifications. These values
    // are immutable and can be shared by chunk workers and both flight predictors.
    private static final HybridMesh.Block SOLID_ANCHOR = new HybridMesh.Block(MicroGrid.FULL,false,true,true);
    private static final HybridMesh.Block TRANSPARENT_ANCHOR = new HybridMesh.Block(MicroGrid.FULL,false,true,false);
    private static final HybridMesh.Block[][][] NATURAL = naturalDescriptors();
    private static HybridMesh.Block[][][] naturalDescriptors() {
        var axes = HybridMesh.LogAxis.values();
        var reliefs = HybridMaterialPolicy.Relief.values();
        var descriptors = new HybridMesh.Block[axes.length][reliefs.length][2];
        for (var axis : axes) for (var relief : reliefs) for (int opaque = 0; opaque <= 1; opaque++) {
            descriptors[axis.ordinal()][relief.ordinal()][opaque] = new HybridMesh.Block(
                    MicroGrid.FULL, true, false, opaque != 0, java.util.List.of(), axis, relief);
        }
        return descriptors;
    }

    private static HybridMesh.Block naturalBlock(BlockState source, boolean occludes) {
        // Leaf transparency and decay distance vary independently of shape.
        // Both the collision window and the render snapshot use this descriptor.
        var relief = SurfaceMaterials.relief(source);
        return NATURAL[NaturalGeometry.logAxis(source).ordinal()][relief.ordinal()][occludes ? 1 : 0];
    }

    // Vanilla slabs and stairs have state-only collision shapes on the half
    // grid. Bake each orientation once, leaving dynamic modded providers alone.
    private static final java.util.concurrent.ConcurrentMap<BlockState,HybridMesh.Block> TRIM =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static HybridMesh.Block trim(BlockState state) {
        var boxes=state.getCollisionShape(EmptyBlockView.INSTANCE,BlockPos.ORIGIN).getBoundingBoxes();
        long mask=MicroGrid.build((x,y,z)->{
            for (var box:boxes) if (box.contains((x+.5)*.25,(y+.5)*.25,(z+.5)*.25)) return true;
            return false;
        });
        if (mask==MicroGrid.FULL) return state.isOpaque() ? SOLID_ANCHOR : TRANSPARENT_ANCHOR;
        return new HybridMesh.Block(mask,false,true,state.isOpaque(),List.of(),HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE,true);
    }

    /** Immutable snapshot; a mesh worker must never retain a live block entity. */
    public record Data(BlockState source,long mask,boolean organic,java.util.List<com.terminaldetector.drmd.world.micro.ThermalBore> bores,int heat,
                       long revision, boolean rigid) {
        public Data(BlockState source, long mask, boolean organic, java.util.List<com.terminaldetector.drmd.world.micro.ThermalBore> bores, int heat) {
            this(source,mask,organic,bores,heat,0,false);
        }
        public Data(BlockState source,long mask,boolean organic){this(source,mask,organic,java.util.List.of(),0);}
        public Data {bores=java.util.List.copyOf(bores);if(revision<0||rigid&&organic||bores.size()>2||heat<0||heat>3)throw new IllegalArgumentException("thermal render bounds");}
        public HybridMaterialPolicy material(){return HybridMaterialPolicy.of(organic,mask,heat,!bores.isEmpty(),false);}
        private HybridMesh.Block meshBlock(boolean occludes,boolean anchorEmpty){
            if (organic && mask == MicroGrid.FULL && heat == 0 && bores.isEmpty()) return naturalBlock(source, occludes);
            var policy=HybridMaterialPolicy.of(organic,mask,heat,!bores.isEmpty(),anchorEmpty);
            var relief = policy.smooth()
                    ? SurfaceMaterials.relief(source)
                    : HybridMaterialPolicy.Relief.DENSE;
            return new HybridMesh.Block(mask, policy.smooth(), policy.anchor(), occludes, bores,
                    NaturalGeometry.logAxis(source), relief, rigid);
        }
    }

    private static boolean occludes(BlockState neighbour, BlockState source) {
        if (neighbour.isOpaque() || neighbour == source) return true;
        return sameLeafMaterial(neighbour, source);
    }

    private static boolean sameLeafMaterial(BlockState neighbour, BlockState source) {
        if (neighbour.getBlock() != source.getBlock() || !(source.getBlock() instanceof LeavesBlock)) return false;
        // Decay distance and persistence change across a continuous canopy without changing its material.
        return neighbour.with(LeavesBlock.DISTANCE, source.get(LeavesBlock.DISTANCE))
                .with(LeavesBlock.PERSISTENT, source.get(LeavesBlock.PERSISTENT)) == source;
    }

    /** Both sides of a listener update sample the same live neighbours. For vanilla
     * leaves only, the two decay properties change neither the centre descriptor
     * nor neighbour occlusion. Preserve modded providers and waterlogging changes. */
    public static boolean unchangedCanopy(BlockView view, BlockState before, BlockState after) {
        return before != after && sameLeafMaterial(before, after)
                && "minecraft".equals(before.getBlock().getRegistryEntry().registryKey().getValue().getNamespace())
                && NaturalGeometry.usesLiveShape(before, view) && NaturalGeometry.usesLiveShape(after, view);
    }

    /** A moving grid provides its own immutable cut data independently of Forge chunk attachments. */
    public interface LocalCuts extends BlockView {
        Data cutAt(BlockPos pos);
    }

    public static HybridMesh.Neighbourhood snapshot(BlockView world, BlockPos origin, Data self) {
        return snapshot(world, origin, self, false, world);
    }

    /** A model bake view has no dimension entry. Read neighbours from its immutable
     * region and take the physical layout from the same client level as the model. */
    public static HybridMesh.Neighbourhood renderSnapshot(BlockView region, BlockPos origin, Data self,
                                                            net.minecraft.world.World level) {
        BlockView owner = level == null || region instanceof LocalCuts || HybridOwnership.virtualAssembly(region)
                ? region : level;
        return snapshot(region, origin, self, false, owner);
    }

    // The physical volume never reads face occlusion. Share identical natural
    // colliders across leaf species and opacity variants without affecting the
    // renderer, which still needs to know which neighbours hide a face.
    static HybridMesh.Neighbourhood collisionSnapshot(BlockView world, BlockPos origin, BlockState source) {
        return snapshot(world, origin, new Data(source, MicroGrid.FULL, true), true, world);
    }

    private static HybridMesh.Neighbourhood snapshot(BlockView world, BlockPos origin, Data self, boolean collision, BlockView profile) {
        var blocks = new HybridMesh.Block[27];
        var halo = ForgeTerrainData.halo(world, origin);
        // Resolve only the resident centre cube, once per synchronous capture.
        // Keep the original owner for dynamic shapes and block entity reads.
        BlockView centre = world;
        if (collision && world instanceof ServerWorld server && !(world instanceof LocalCuts)
                && CubicAvailability.onWorldThread(server) && !HybridOwnership.virtualAssembly(server)) {
            var cube = D6ChunkPos.ofBlock(origin.getX(), origin.getY(), origin.getZ());
            var loaded = CubicAvailability.fullColumnAt(server, cube);
            if (loaded != null) centre = loaded;
        }
        BlockState previous = null;
        HybridMesh.Block descriptor = null;
        int index = 0;
        var p = new BlockPos.Mutable();
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) for (int x=-1;x<=1;x++) {
            if (x == 0 && y == 0 && z == 0) {
                blocks[index++] = self.meshBlock(collision || self.source.isOpaque(), true);
                continue;
            }
            p.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
            var owner = halo == null ? world : halo.at(p.getX(), p.getY(), p.getZ());
            // Unknown boundaries pin their shared vertices only for this capture.
            if (owner == null) {
                blocks[index++] = DYNAMIC_ANCHOR;
                continue;
            }
            var state = (owner == world ? centre : owner).getBlockState(p);
            // Only naturalBlock and AIR are pure functions of the palette
            // state here. Local cuts, carved cells and mechanisms remain live.
            if (collision && !(owner instanceof LocalCuts)) {
                if (state == previous) {
                    blocks[index++] = descriptor;
                    continue;
                }
                if (state.isAir() || NaturalGeometry.applies(state)) {
                    previous = state;
                    descriptor = state.isAir() ? HybridMesh.Block.AIR : naturalBlock(state, true);
                    blocks[index++] = descriptor;
                    continue;
                }
            }
            blocks[index++] = neighbour(owner, p, state, self.source, collision);
        }
        return neighbourhood(profile, origin, blocks);
    }

    private static HybridMesh.Neighbourhood neighbourhood(BlockView view, BlockPos pos, HybridMesh.Block[] blocks) {
        var centre = blocks[13];
        int sites = centre.sculptable() && SurfaceMaterials.extreme(view)
                ? GroundRelief.sites(pos.getX(), pos.getY(), pos.getZ()) : 0;
        return new HybridMesh.Neighbourhood(List.of(blocks), sites);
    }

    private static HybridMesh.Block neighbour(BlockView world, BlockPos p, BlockState state,
                                                 BlockState source, boolean collision) {
        Data local = world instanceof LocalCuts body ? body.cutAt(p) : null;
        if (local != null) return local.meshBlock(collision || occludes(local.source,source), false);
        if (state.getBlock() instanceof OrganicBlock organic)
            return naturalBlock(organic.source(), collision || occludes(organic.source(),source));
        if (state.getBlock() instanceof CarvedBlock) {
            var data = ForgeTerrainData.at(world,p);
            return data == null ? SOLID_ANCHOR : data.meshBlock(collision || occludes(data.source,source),false);
        }
        if (NaturalGeometry.applies(state)) return naturalBlock(state, collision || occludes(state,source));
        if (state.isAir()) return HybridMesh.Block.AIR;
        if (state.getBlock() instanceof net.minecraft.block.FluidBlock
                || state.getBlock() instanceof net.minecraft.block.PlantBlock && state.getCollisionShape(world,p).isEmpty()) {
            // Submerged plants keep the same boundary as the surrounding water.
            return state.getFluidState().isEmpty() ? HybridMesh.Block.AIR : HybridMesh.Block.FLUID;
        }
        // A moving machine supplies its own shape. Only pin the neighbouring interface.
        if (HybridOwnership.dynamic(state)) return DYNAMIC_ANCHOR;
        var type=state.getBlock().getClass();
        if (type==net.minecraft.block.SlabBlock.class || type==net.minecraft.block.StairsBlock.class)
            return TRIM.computeIfAbsent(state,HybridTerrain::trim);
        boolean full=state.isFullCube(world,p);
        if (collision) return full ? SOLID_ANCHOR : DYNAMIC_ANCHOR;
        boolean hides=state.isOpaqueFullCube(world,p) || (full && state==source);
        if (full) return hides ? SOLID_ANCHOR : TRANSPARENT_ANCHOR;
        return hides ? new HybridMesh.Block(0,false,true,true) : DYNAMIC_ANCHOR;
    }

    /** One synchronous capture of a moving character. Adjacent samples overlap
     * in 18 of 27 positions. The caller has established residency for every
     * requested halo, including its vertical neighbours. No world references
     * or palette data are kept between motor ticks or across portal transfers. */
    public static final class CollisionWindow {
        @FunctionalInterface public interface Reader { BlockState at(BlockPos pos); }
        private final BlockView view;
        private final Reader reader;
        private final int minY,minZ,rows,columns;
        private final HybridMesh.Block[] samples;
        private final int[] planes=new int[3];
        private final HybridMesh.Block[] patch=new HybridMesh.Block[27];
        private final BlockPos.Mutable cursor=new BlockPos.Mutable();

        public CollisionWindow(BlockView view, Reader reader, int y0, int y1, int z0, int z1) {
            this.view=view;
            this.reader=reader;
            minY=y0-1;
            minZ=z0-1;
            rows=y1-y0+3;
            columns=z1-z0+3;
            if (rows<3 || rows>64 || columns<3 || columns>64)
                throw new IllegalArgumentException("Invalid collision window");
            samples=new HybridMesh.Block[3*rows*columns];
        }

        // The motor traverses X, Y, Z. Three consecutive YZ planes cover its
        // entire stencil. A direction change replaces just the evicted plane.
        private int plane(int x) {
            int slot=Math.floorMod(x,3);
            int begin=slot*rows*columns;
            if(planes[slot]!=x) {
                java.util.Arrays.fill(samples,begin,begin+rows*columns,null);
                planes[slot]=x;
            }
            return begin;
        }

        public net.minecraft.util.shape.VoxelShape shape(BlockState source, BlockPos origin) {
            int ox=origin.getX(), oy=origin.getY(), oz=origin.getZ();
            boolean interior=true;
            for(int dx=-1; dx<=1; dx++) {
                int x=ox+dx;
                int offset=plane(x)+(oy-1-minY)*columns+(oz-1-minZ);
                for(int dy=-1; dy<=1; dy++,offset+=columns) for(int dz=-1; dz<=1; dz++) {
                    int slot=offset+dz+1;
                    var sample=samples[slot];
                    int index=13+dy*9+dz*3+dx;
                    if(sample==null) {
                        if(index==13) sample=naturalBlock(source,true);
                        else {
                            cursor.set(x,oy+dy,oz+dz);
                            sample=neighbour(view,cursor,reader.at(cursor),source,true);
                        }
                        samples[slot]=sample;
                    }
                    patch[index]=sample;
                    interior &= sample.mask()==MicroGrid.FULL && sample.bores().isEmpty()
                            && sample.logAxis()==HybridMesh.LogAxis.NONE;
                }
            }
            // Every incident vertex is surrounded by material. No bend, bore,
            // log radius or cold fracture can move an interior corner.
            if(interior) return net.minecraft.util.shape.VoxelShapes.fullCube();
            // List.of copies the 27 descriptors. The shape cache must never
            // retain the scratch array that the next query will overwrite.
            return NaturalGeometry.shape(neighbourhood(view,origin,patch));
        }
    }
}
