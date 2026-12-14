package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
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
        var relief = HybridMaterialPolicy.Relief.forHardness(source.getHardness(EmptyBlockView.INSTANCE, BlockPos.ORIGIN));
        return NATURAL[NaturalGeometry.logAxis(source).ordinal()][relief.ordinal()][occludes ? 1 : 0];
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
                    ? HybridMaterialPolicy.Relief.forHardness(source.getHardness(EmptyBlockView.INSTANCE, BlockPos.ORIGIN))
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
        return snapshot(world, origin, self, false);
    }

    // The physical volume never reads face occlusion. Share identical natural
    // colliders across leaf species and opacity variants without affecting the
    // renderer, which still needs to know which neighbours hide a face.
    static HybridMesh.Neighbourhood collisionSnapshot(BlockView world, BlockPos origin, BlockState source) {
        return snapshot(world, origin, new Data(source, MicroGrid.FULL, true), true);
    }

    private static HybridMesh.Neighbourhood snapshot(BlockView world, BlockPos origin, Data self, boolean collision) {
        var blocks = new HybridMesh.Block[27];
        int index = 0;
        var p = new BlockPos.Mutable();
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) for (int x=-1;x<=1;x++) {
            if (x == 0 && y == 0 && z == 0) {
                blocks[index++] = self.meshBlock(collision || self.source.isOpaque(), true);
                continue;
            }
            p.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
            BlockState state = world.getBlockState(p);
            Data local = world instanceof LocalCuts body ? body.cutAt(p) : null;
            if (local != null) {
                blocks[index++] = local.meshBlock(occludes(local.source, self.source), false);
            } else if (state.getBlock() instanceof OrganicBlock organic) {
                blocks[index++] = naturalBlock(organic.source(), collision || occludes(organic.source(), self.source));
            } else if (state.getBlock() instanceof CarvedBlock) {
                Object attachment=ForgeTerrainData.at(world, p);
                if (attachment instanceof Data data) {
                    blocks[index++] = data.meshBlock(occludes(data.source,self.source),false);
                } else blocks[index++] = SOLID_ANCHOR;
            } else if (NaturalGeometry.applies(state)) {
                blocks[index++] = naturalBlock(state, collision || occludes(state, self.source));
            } else if (state.isAir() || state.getBlock() instanceof net.minecraft.block.FluidBlock
                    || (state.getBlock() instanceof net.minecraft.block.PlantBlock
                        && state.getCollisionShape(world, p).isEmpty())) {
                // Grass and flowers do not support a load. Treating them as structural
                // anchors pinned all four corners of naturally vegetated slopes.
                blocks[index++] = HybridMesh.Block.AIR;
            }
            else if (HybridOwnership.dynamic(state)) {
                // Pin the interface but never hide it behind a moving or partial machine.
                // Its own block retains both the collider and its render data.
                blocks[index++] = DYNAMIC_ANCHOR;
            } else {
                boolean full=state.isFullCube(world,p);
                boolean hides=state.isOpaqueFullCube(world,p) || (full && state.equals(self.source));
                if (full) blocks[index++] = hides ? SOLID_ANCHOR : TRANSPARENT_ANCHOR;
                else blocks[index++] = hides ? new HybridMesh.Block(0,false,true,true) : DYNAMIC_ANCHOR;
            }
        }
        return new HybridMesh.Neighbourhood(List.of(blocks));
    }
}
