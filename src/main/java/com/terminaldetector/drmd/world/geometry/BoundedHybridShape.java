package com.terminaldetector.drmd.world.geometry;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.OffsetDoubleList;
import net.minecraft.util.shape.ArrayVoxelShape;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import java.util.List;

/** Conservative raster on a fixed grid: never create a Cartesian product of warped coordinates. */
public final class BoundedHybridShape extends ArrayVoxelShape {
    public static final int CELLS=HybridCellRaster.SIZE;
    public static final double PITCH=HybridCellRaster.PITCH,MIN=HybridCellRaster.MIN,MAX=HybridCellRaster.MAX;
    // Keep serving newly explored terrain after reaching capacity. Identical concurrent misses share one raster.
    private static final LoadingCache<HybridMesh.Neighbourhood, VoxelShape> SHAPES =
            CacheBuilder.newBuilder().maximumSize(4096).build(CacheLoader.from(
                    key -> BoundedHybridShape.from(new HybridMesh(key),key)));

    public static VoxelShape from(HybridMesh.Neighbourhood neighbourhood) {
        return SHAPES.getUnchecked(neighbourhood);
    }

    // Walking paths frequently examine hundreds of cold blocks that are
    // never walked on. Keep only a scalar per distinct immutable neighbourhood.
    private static final LoadingCache<HybridMesh.Neighbourhood, Double> PATH_HEIGHTS =
            CacheBuilder.newBuilder().maximumSize(2048).build(CacheLoader.from(
                    key -> HybridCellRaster.pathHeight(new HybridMesh(key))));

    static double pathHeight(HybridMesh.Neighbourhood key) {
        var existing = SHAPES.getIfPresent(key);
        if (existing != null) return existing.isEmpty() ? 0 : existing.getMax(Direction.Axis.Y);
        return PATH_HEIGHTS.getUnchecked(key);
    }

    // Only for the two vanilla fluid face predicates. In 1.21.1 they require
    // an extremum exactly on the unit boundary AND sample the outermost grid
    // slice. The padded raster spans [-.5,1.5], so an occupied outer slice
    // would itself put that extremum outside the unit block. Only the canonical
    // full cube passes. Never substitute this result for a physics or ray query.
    public static VoxelShape fluidBoundary(HybridMesh.Neighbourhood neighbourhood) {
        var existing = SHAPES.getIfPresent(neighbourhood);
        if (existing != null) return existing;
        return new HybridMesh(neighbourhood).unwarpedFullCube() ? VoxelShapes.fullCube() : VoxelShapes.empty();
    }

    private static final int MAX_CACHED_BOXES = 512;
    private static final byte[] DIRECT_DECOMPOSITION = new byte[0];
    private volatile byte[] boardingBoxes;

    /** This immutable raster lies on a fixed 1/16 grid. The flight capture can reuse its decomposition
     * with six bytes per box. Complex outliers use the original traversal without retaining a large array. */
    public void forEachBoardingBox(VoxelShapes.BoxConsumer visitor) {
        byte[] boxes = boardingBoxes;
        if (boxes == null) {
            var decomposition = getBoundingBoxes();
            boxes = DIRECT_DECOMPOSITION;
            if (decomposition.size() <= MAX_CACHED_BOXES) {
                boxes = new byte[decomposition.size() * 6];
                int i = 0;
                for (var box : decomposition) {
                    boxes[i++] = gridIndex(box.minX);
                    boxes[i++] = gridIndex(box.minY);
                    boxes[i++] = gridIndex(box.minZ);
                    boxes[i++] = gridIndex(box.maxX);
                    boxes[i++] = gridIndex(box.maxY);
                    boxes[i++] = gridIndex(box.maxZ);
                }
            }
            boardingBoxes = boxes;
        }
        if (boxes == DIRECT_DECOMPOSITION) {
            forEachBox(visitor);
            return;
        }
        for (int i = 0; i < boxes.length; i += 6) {
            visitor.consume(MIN + boxes[i] * PITCH, MIN + boxes[i + 1] * PITCH, MIN + boxes[i + 2] * PITCH,
                    MIN + boxes[i + 3] * PITCH, MIN + boxes[i + 4] * PITCH, MIN + boxes[i + 5] * PITCH);
        }
    }

    // Most terrain contacts are swept bodies, so defer the immutable polygon
    // snapshot until the first pick. The key is already owned by SHAPES.
    private final HybridMesh.Neighbourhood geometry;
    private volatile HybridCellRaster.Surface surface;

    private static final class SurfaceHit extends BlockHitResult {
        final long owner;
        SurfaceHit(Vec3d point, Direction side, BlockPos pos, long owner) {
            super(point, side, pos, owner==0);
            this.owner=owner;
        }

        @Override public BlockHitResult withSide(Direction side) {
            return new SurfaceHit(getPos(),side,getBlockPos(),owner);
        }
    }

    /** Only the server's own geometric ray can identify the edited quarter. */
    public static long pickedCell(BlockHitResult hit) {
        return hit instanceof SurfaceHit contact ? contact.owner : 0;
    }

    @Override public BlockHitResult raycast(Vec3d from, Vec3d to, BlockPos pos) {
        if (geometry==null && surface==null) return super.raycast(from,to,pos);
        return trace(from,to,pos,0,0,0);
    }

    private BlockHitResult trace(Vec3d from, Vec3d to, BlockPos pos, double x, double y, double z) {
        var shell=surface;
        if (shell==null) {
            shell=new HybridCellRaster.Surface(new HybridMesh(geometry));
            surface=shell;
        }
        var hit=shell.trace(from.x-pos.getX()-x,from.y-pos.getY()-y,from.z-pos.getZ()-z,
                to.x-from.x,to.y-from.y,to.z-from.z);
        if (hit==null) return null;
        return new SurfaceHit(from.lerp(to,hit.fraction()),Direction.getFacing(hit.nx(),hit.ny(),hit.nz()),pos,hit.owner());
    }

    // BlockCollisionSpliterator shifts shapes before returning them. A plain
    // ArrayVoxelShape there loses the cached decomposition and walks the entire
    // 32³ raster again for each neighbouring hull cell. Keep the original voxel
    // set and point lists for intersection/raycast, only reuse the immutable boxes.
    @Override public VoxelShape offset(double x,double y,double z) {
        return isEmpty() ? VoxelShapes.empty() : new Shifted(this,x,y,z);
    }

    private static final class Shifted extends VoxelShape {
        private final BoundedHybridShape source;
        private final double x,y,z;
        private final DoubleList xs,ys,zs;

        Shifted(BoundedHybridShape source,double x,double y,double z) {
            super(source.voxels);
            this.source=source;
            this.x=x;this.y=y;this.z=z;
            xs=new OffsetDoubleList(source.getPointPositions(Direction.Axis.X),x);
            ys=new OffsetDoubleList(source.getPointPositions(Direction.Axis.Y),y);
            zs=new OffsetDoubleList(source.getPointPositions(Direction.Axis.Z),z);
        }

        @Override public VoxelShape offset(double dx,double dy,double dz) {
            return new Shifted(source,x+dx,y+dy,z+dz);
        }

        @Override public BlockHitResult raycast(Vec3d from, Vec3d to, BlockPos pos) {
            if (source.geometry==null && source.surface==null) return super.raycast(from,to,pos);
            return source.trace(from,to,pos,x,y,z);
        }

        @Override public DoubleList getPointPositions(Direction.Axis axis) {
            return axis==Direction.Axis.X ? xs : axis==Direction.Axis.Y ? ys : zs;
        }

        @Override public void forEachBox(VoxelShapes.BoxConsumer visitor) {
            source.forEachBoardingBox((a,b,c,d,e,f)->visitor.consume(a+x,b+y,c+z,d+x,e+y,f+z));
        }
    }

    private static byte gridIndex(double coordinate) {
        return (byte)Math.round((coordinate - MIN) / PITCH);
    }

    private BoundedHybridShape(BitSetVoxelSet cells, HybridMesh.Neighbourhood geometry, HybridCellRaster.Surface surface) {
        super(cells,coordinates(),coordinates(),coordinates());
        this.geometry=geometry;
        this.surface=surface;
    }
    private static double[] coordinates() {
        var points=new double[CELLS+1];
        for(int i=0;i<=CELLS;i++)points[i]=MIN+i*PITCH;
        return points;
    }
    /** Same face triangulation as the render mesh, conservatively quantized only to the fixed1/16 collider. */
    public static VoxelShape from(HybridMesh mesh) {
        return from(mesh,null);
    }
    private static VoxelShape from(HybridMesh mesh, HybridMesh.Neighbourhood geometry) {
        if (mesh.unwarpedFullCube()) return VoxelShapes.fullCube();
        var occupied=HybridCellRaster.raster(mesh);
        if(occupied.isEmpty())return VoxelShapes.empty();
        var cells=new BitSetVoxelSet(CELLS,CELLS,CELLS);
        for(int i=occupied.nextSetBit(0);i>=0;i=occupied.nextSetBit(i+1))cells.set(i%CELLS,i/(CELLS*CELLS),(i/CELLS)%CELLS);
        return new BoundedHybridShape(cells,geometry,geometry==null ? new HybridCellRaster.Surface(mesh) : null);
    }
    public static VoxelShape from(List<HybridMesh.Bounds> boxes) {
        if(boxes.size()>64)throw new IllegalArgumentException("Hybrid block has more than 64 occupied quarter cells");
        if(boxes.isEmpty())return VoxelShapes.empty();
        var cells=new BitSetVoxelSet(CELLS,CELLS,CELLS);
        for(var b:boxes) {
            int x0=lower(b.minX()),y0=lower(b.minY()),z0=lower(b.minZ());
            int x1=upper(b.maxX()),y1=upper(b.maxY()),z1=upper(b.maxZ());
            for(int y=y0;y<y1;y++)for(int z=z0;z<z1;z++)for(int x=x0;x<x1;x++)cells.set(x,y,z);
        }
        return new BoundedHybridShape(cells,null,null);
    }
    private static int lower(double value) {check(value);return (int)Math.floor((value-MIN)/PITCH);}
    private static int upper(double value) {check(value);return (int)Math.ceil((value-MIN)/PITCH);}
    private static void check(double value) {
        if(!Double.isFinite(value)||value<MIN||value>MAX)throw new IllegalArgumentException("Hybrid bounds exceed fixed collider domain");
    }
}
