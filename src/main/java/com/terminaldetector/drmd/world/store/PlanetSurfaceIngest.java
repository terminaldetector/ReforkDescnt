package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.LinkedHashMap;

/** Bounded radial surveys. Only owner-thread reads of existing FULL sections.
 * The async storage worker receives a tile key, never a world or a chunk. */
final class PlanetSurfaceIngest {
    private static final int CAP = 4096, CELLS_PER_TICK = 2;
    private static final int LOAD = Integer.MIN_VALUE;
    private final PlanetScale scale;
    private final SurfaceLookupBudget disk = new SurfaceLookupBudget();
    private final LinkedHashMap<Cell,Integer> edits = new LinkedHashMap<>();
    private final LinkedHashMap<Cell,Integer> arrivals = new LinkedHashMap<>();
    private Long salt;

    PlanetSurfaceIngest(PlanetScale scale) { this.scale = scale; }

    record Cell(SurfaceChart face, int u, int v) {
        long key(PlanetScale scale) { return face.key(scale,u >> 9,v >> 9); }
        int i() { return (u >> 4) & 31; }
        int j() { return (v >> 4) & 31; }
        boolean touchesPeak(PlanetScale scale, int row, int previous) {
            // Conservatively include four shallow relief rows anywhere in
            // the footprint, regardless of which edge received the edit.
            double a=Math.max(Math.abs(u),Math.abs(u+16));
            double b=Math.max(Math.abs(v),Math.abs(v+16));
            double radius=scale.earthRadius()+previous-5;
            return (row+1.0)*(row+1.0)+a*a+b*b >= radius*radius;
        }
    }

    void loaded(int x,int y,int z) { queue(x+8,y+8,z+8,false); }
    void edited(int x,int y,int z) { queue(x,y,z,true); }

    private void queue(int x,int worldY,int z,boolean edit) {
        int y = worldY - scale.earthCenterY();
        double r = scale.earthRadius();
        double d2 = (double)x*x + (double)y*y + (double)z*z;
        // Exclude the Moon, station hulls and deep geology. Changes and arrivals
        // in the same 16x16 footprint coalesce irrespective of the cube's depth.
        if (d2 < (r-160)*(r-160) || d2 > (r+256)*(r+256)) return;
        var face = SurfaceChart.face(x+.5,y+.5,z+.5);
        var cell = new Cell(face, (int)face.u(x,y) & ~15, (int)face.v(y,z) & ~15);
        int row = face.row(face.axis() == 0 ? x : face.axis() == 1 ? y : z);
        var queue = edit ? edits : arrivals;
        if (edit) arrivals.remove(cell);
        else if (edits.containsKey(cell)) return;
        queue.merge(cell,edit ? row : LOAD,Math::max);
        if (queue.size() > CAP) queue.pollFirstEntry();
    }

    void clear() {
        arrivals.clear();
        edits.clear();
        disk.reset();
    }

    void tick(ServerWorld world, SurfaceStore store, int tick) {
        if (edits.isEmpty() && arrivals.isEmpty()) return;
        if (salt == null) salt = PlanetCoast.seed(world.getChunkManager().getNoiseConfig());
        disk.beginPlayer(store,tick,CELLS_PER_TICK);
        int budget = CELLS_PER_TICK;
        for (int i=0, n=Math.min(edits.size()+arrivals.size(),8); i<n && budget>0; i++) {
            var queue = edits.isEmpty() ? arrivals : edits;
            var entry = queue.pollFirstEntry();
            var cell = entry.getKey();
            long key = cell.key(scale);
            var tile = disk.read(key);
            if (tile == null && !disk.absent(key)) {
                queue.put(cell,entry.getValue());
                continue;
            }
            budget--;
            int u = cell.i(), v = cell.j();
            int previous = tile == null ? SurfaceSection.NO_HEIGHT : tile.height(u,v);
            var result = measure(world,cell,previous,entry.getValue());
            if (result == null) {
                // A sparse load is no evidence that a roof has gone away.
                // An edit that could reach it must withdraw the old sample
                // even if the newly exposed cube is no longer available.
                if (previous == SurfaceSection.NO_HEIGHT || entry.getValue()==LOAD
                        || !cell.touchesPeak(scale,entry.getValue(),previous) || !tile.forget(u,v)) continue;
            } else {
                if (tile == null) tile = new SurfaceSection();
                if (!tile.set(u,v,result.top,result.rgb,result.drop,result.detail)) continue;
            }
            store.publishChart(key,tile);
            disk.invalidate(key);
            SurfaceStreamer.invalidate(key);
        }
    }

    private record Sample(int top, int rgb, int drop, long detail) {}

    private Sample measure(ServerWorld world, Cell cell, int previous, int editedRow) {
        var face = cell.face;
        int start = editedRow;
        // Find the outward envelope from the same density salt used by the
        // generator. A former raised peak and a new roof both extend the scan.
        for (int a=0;a<=16;a+=8) for (int b=0;b<=16;b+=8) {
            int u=cell.u+a, v=cell.v+b;
            double elevation = Math.max(-PlanetCoast.SEA_DEPTH,face.elevation(scale,salt,u,v));
            start=Math.max(start,(int)Math.ceil(SurfaceChart.outwardAt(scale,u,v,Math.max(elevation,previous)))+2);
        }
        int[] heights = new int[256];
        int count = 0, peak = Integer.MIN_VALUE, colour = 0;
        var pos = new BlockPos.Mutable();
        int centre = scale.earthCenterY();
        // Traversing a chart column can cross X or Z chunks too. Check each
        // volume once and never call getChunk or sample a height map.
        for (int row=start, limit=start-191; row>=limit && count<256; ) {
            int signed = face.row(row);
            int x0=(int)face.x(cell.u,signed*face.sign());
            int y0=centre+(int)face.y(cell.u,signed*face.sign(),cell.v);
            int z0=(int)face.z(signed*face.sign(),cell.v);
            var chunk=CubicAvailability.fullColumnAt(world,D6ChunkPos.ofBlock(x0,y0,z0));
            if (chunk == null) return null;
            var section=chunk.getSection(world.getSectionIndex(y0));
            if (section == null) return null;
            int base = row & ~15;
            if (!section.isEmpty()) {
                for (int j=0;j<16;j++) for (int i=0;i<16;i++) {
                    int index=i+16*j;
                    if (heights[index]!=0) continue;
                    int u=cell.u+i, v=cell.v+j;
                    for (int w=row;w>=base;w--) {
                        int axis = face.row(w)*face.sign();
                        int x=(int)face.x(u,axis), y=centre+(int)face.y(u,axis,v), z=(int)face.z(axis,v);
                        var state=section.getBlockState(x & 15,y & 15,z & 15);
                        if (state.isAir()) continue;
                        pos.set(x,y,z);
                        int drop=state.getBlock() instanceof CarvedBlock && state.getFluidState().isEmpty()
                                ? drop(chunk,pos,face) : 0;
                        double outward=w+1-drop*.25;
                        int h=(int)Math.round((Math.sqrt(outward*outward+(u+.5)*(u+.5)+(v+.5)*(v+.5))
                                - scale.earthRadius())*4);
                        heights[index]=h+32768; // zero is unmeasured
                        if (h>peak) {
                            peak=h;
                            colour=SurfaceIngest.residentColourAt(chunk,pos);
                        }
                        count++;
                        break;
                    }
                }
            }
            row=base-1;
        }
        if (count!=256) return null;
        long detail=0;
        int cap=0;
        for (int i=0;i<heights.length;i++) {
            int missing=peak+32768-heights[i];
            if (missing==0) cap++;
            int quadrant=((i>>3)&1)+((i>>6)&2);
            detail+=(long)Math.min(16,missing)<<(16*quadrant);
        }
        int top=-Math.floorDiv(-peak,4);
        return new Sample(top,colour,top*4-peak,SurfaceRelief.finish(detail,cap));
    }

    private static int drop(WorldChunk chunk,BlockPos pos,SurfaceChart face) {
        if (chunk.getBlockEntities().get(pos) instanceof CarvedBlockEntity owner)
            return owner.geometryReadOnly() ? 0 : missingLayers(owner.mask(),face);
        var tag=chunk.getBlockEntityNbt(pos);
        return SurfaceIngest.validPendingMask(tag) ? missingLayers(tag.getLong("mask"),face) : 0;
    }

    /** The outer layers of a HyRender voxel rotate with the chart normal. */
    static int missingLayers(long mask, SurfaceChart face) {
        if (mask==0) return 0;
        for (int d=0; d<4; d++) {
            int w=(face.sign()>0 ? 3-d : d)*face.sign();
            for (int u=0;u<4;u++) for (int v=0;v<4;v++)
                if (MicroGrid.get(mask,(int)face.x(u,w),(int)face.y(u,w,v),(int)face.z(w,v))) return d;
        }
        return 0;
    }
}
