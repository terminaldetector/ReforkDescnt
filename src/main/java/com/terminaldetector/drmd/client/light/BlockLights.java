package com.terminaldetector.drmd.client.light;

import com.terminaldetector.drmd.client.flight.BoardingClient;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCycle;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Render thread only. Index static lamps once per tick and transform ship lamps
 * on the same interpolated pose as BlockBodyRenderer on every render pass. */
public final class BlockLights {
    private BlockLights() {}
    private static final int TILE_BUDGET=128, PALETTE_BUDGET=8, HULLS=8, CELLS_PER_HULL=512;
    private static final Map<D6ChunkPos,Page> pages=new HashMap<>();
    private static final Map<BlockBodyEntity,Hull> hulls=new LinkedHashMap<>();
    private static final ArrayList<Page> work=new ArrayList<>(27);
    private static final Candidates fixed=new Candidates(48);
    private static ClientWorld owner;
    private static long lastTick=Long.MIN_VALUE;

    public static void clear() {
        owner=null;
        lastTick=Long.MIN_VALUE;
        pages.clear();
        hulls.clear();
        work.clear();
        fixed.reset();
    }

    public static void collect(ClientWorld world, Vec3d eye, float tickDelta, LightCollector lights) {
        if (world!=owner) {
            clear();
            owner=world;
        }
        if (world==null || !CubicAvailability.onWorldThread(world)) return;
        long tick=world.getTime();
        if (tick!=lastTick) {
            lastTick=tick;
            refresh(world,eye,tick);
            refreshHulls(world,eye,tick);
        }
        for (int i=0;i<fixed.size;i++) {
            Lamp lamp=fixed.lamps[i];
            if (lamp.live) lamp.emit(lights,lamp.position);
        }
        for (var entry:hulls.entrySet()) {
            var body=entry.getKey();
            var hull=entry.getValue();
            if (!body.isRemoved() && body.shapeRevision()==hull.revision && hull.sources.size!=0)
                hull.emit(body,tickDelta,lights);
        }
    }

    /** Listener updates invalidate only the affected four-block tile. No world
     * reads in the listener, even during mass placement or fluid propagation. */
    public static void changed(ClientWorld world, BlockPos pos, BlockState previous, BlockState state) {
        if (world!=owner) return;
        // A geometry packet can change a lamp's source/mask without replacing its carrier state.
        if (!(state.getBlock() instanceof CarvedBlock || previous.getBlock() instanceof CarvedBlock)
                && (previous==state || (previous.getLuminance()==0 && state.getLuminance()==0))) return;
        Page page=pages.get(D6ChunkPos.ofBlock(pos.getX(),pos.getY(),pos.getZ()));
        if (page==null) return;
        int i=((pos.getX()&15)>>2) | (pos.getZ()&12) | ((pos.getY()&12)<<2);
        page.dirty|=1L<<i;
        if (page.bins[i]!=null) page.bins[i].live=false;
        if (page.bins[i+64]!=null) page.bins[i+64].live=false;
    }

    private static void refresh(ClientWorld world,Vec3d eye,long tick) {
        var centre=D6ChunkPos.ofBlock((int)Math.floor(eye.x),(int)Math.floor(eye.y),(int)Math.floor(eye.z));
        work.clear();
        fixed.reset();
        // Probe each of the 27 neighbouring XYZ cubes once. Neither a loaded
        // column nor a packed vanilla Y coordinate proves cubic residency.
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) for (int x=-1;x<=1;x++) {
            var cube=new D6ChunkPos(centre.x()+x,centre.y()+y,centre.z()+z);
            var column=CubicAvailability.fullColumnAt(world,cube);
            if (column==null) continue;
            var section=column.getSection(world.getSectionIndex(cube.minBlockY()));
            if (section==null || section.isEmpty()) continue;
            Page page=pages.get(cube);
            if (page==null || page.section!=section || page.column!=column) {
                page=new Page(cube,section,column);
                pages.put(cube,page);
            }
            page.seen=tick;
            page.distance=eye.squaredDistanceTo(cube.minBlockX()+8,cube.minBlockY()+8,cube.minBlockZ()+8);
            work.add(page);
        }
        pages.values().removeIf(page->page.seen!=tick);
        work.sort(Comparator.comparingInt(Page::priority).thenComparingDouble(page->page.distance));
        int budget=TILE_BUDGET, palettes=PALETTE_BUDGET;
        for (Page page:work) {
            if (budget>0 && page.pending==0 && (tick>=page.due || page.due-tick>40) && palettes>0) {
                palettes--;
                if (page.section.hasAny(s->s.getLuminance()>0 || s.getBlock() instanceof CarvedBlock)) page.pending=-1L;
                else {
                    Arrays.fill(page.bins,null);
                    page.dirty=0;
                }
                page.due=tick+40;
            }
            while (budget>0 && (page.dirty|page.pending)!=0) {
                int i=Long.numberOfTrailingZeros(page.dirty!=0 ? page.dirty : page.pending);
                page.dirty&=~(1L<<i);
                page.pending&=~(1L<<i);
                page.scan(i);
                budget--;
            }
            if (page.distance<42*42) for (Lamp lamp:page.bins)
                if (lamp!=null && lamp.live) fixed.offer(eye,lamp.position,lamp.level,lamp);
        }
    }

    private static final class Page {
        final D6ChunkPos cube;
        final ChunkSection section;
        final WorldChunk column;
        final BlockPos.Mutable probe=new BlockPos.Mutable();
        final Lamp[] bins=new Lamp[128];
        long seen,due,dirty,pending;
        double distance;
        Page(D6ChunkPos cube,ChunkSection section,WorldChunk column) {
            this.cube=cube; this.section=section; this.column=column;
        }
        int priority() { return dirty!=0 ? 0 : pending!=0 ? 1 : due==0 ? 2 : 3; }

        // A lava lake contributes one representative per four-block tile.
        // A second material can keep its own colour beside the first.
        void scan(int slot) {
            int bx=(slot&3)*4,bz=slot&12,by=(slot>>4)*4;
            BlockState best=null,other=null;
            int rank=0,second=0,primary=0,alternate=0;
            long primaryMask=-1L, alternateMask=-1L;
            for(int y=by;y<by+4;y++) for(int z=bz;z<bz+4;z++) for(int x=bx;x<bx+4;x++) {
                BlockState state=section.getBlockState(x,y,z);
                long mask=-1L;
                if (state.getBlock() instanceof CarvedBlock) {
                    probe.set(cube.minBlockX()+x,cube.minBlockY()+y,cube.minBlockZ()+z);
                    if (!(column.getBlockEntities().get(probe) instanceof CarvedBlockEntity cell)
                            || cell.isRemoved() || cell.mask()==0) continue;
                    state=cell.source();
                    mask=cell.mask();
                }
                int level=state.getLuminance();
                if (level==0) continue;
                int score=level*16+y-by;
                int local=(y<<8)|(z<<4)|x;
                if (score>rank) {
                    if (best!=null && different(state,best)) {
                        other=best; second=rank; alternate=primary; alternateMask=primaryMask;
                    }
                    rank=score; best=state; primary=local; primaryMask=mask;
                } else if (score>second && different(state,best)) {
                    other=state; second=score; alternate=local; alternateMask=mask;
                }
            }
            Lamp a=lamp(best,primary,primaryMask),b=lamp(other,alternate,alternateMask);
            bins[slot]=a;
            bins[slot+64]=b!=null && a.rgb!=b.rgb ? b : null;
        }

        private static boolean different(BlockState a,BlockState b) {
            return a.getBlock()!=b.getBlock() || a.getBlock() instanceof PortalPanelBlock
                    && !a.get(PortalPanelBlock.CHANNEL).equals(b.get(PortalPanelBlock.CHANNEL));
        }

        private Lamp lamp(BlockState state,int local,long mask) {
            return state==null ? null : new Lamp(state,new Vec3d(cube.minBlockX()+(local&15)+.5,
                    cube.minBlockY()+(local>>8)+.5,cube.minBlockZ()+((local>>4)&15)+.5),mask);
        }
    }

    private static void refreshHulls(ClientWorld world,Vec3d eye,long tick) {
        int count=0,visited=0;
        for (var body:BodySpatialIndex.query(world,new Box(eye,eye).expand(28))) {
            if (++visited>96) break;
            var visible=body.visibleCells();
            // A cloud of loose, unlit rubble must not take every ship slot.
            if (visible.isEmpty() || visible.size()==1 && visible.getFirst().state().getLuminance()==0) continue;
            Hull hull=hulls.computeIfAbsent(body,key->new Hull());
            hull.seen=tick;
            hull.scan(body,eye);
            if (++count>=HULLS) break;
        }
        hulls.values().removeIf(hull->hull.seen!=tick);
    }

    private static final class Hull {
        Candidates sources=new Candidates(12), rebuilding=new Candidates(12);
        boolean replacing;
        long seen,revision=Long.MIN_VALUE;
        int cursor;
        Vec3d search;
        void scan(BlockBodyEntity body,Vec3d eye) {
            var cells=body.visibleCells();
            if (revision!=body.shapeRevision() || cursor>cells.size()) {
                revision=body.shapeRevision();
                cursor=0;
                sources.reset();
                rebuilding.reset();
                replacing=false;
                search=null;
            }
            if (cursor==cells.size()) {
                if (body.worldToLocal(eye).squaredDistanceTo(search)<64) return;
                cursor=0;
                search=null;
                replacing=true;
                rebuilding.reset();
            }
            if (search==null) search=body.worldToLocal(eye);
            int end=Math.min(cells.size(),cursor+CELLS_PER_HULL);
            while (cursor<end) {
                var cell=cells.get(cursor++);
                int level=cell.state().getLuminance();
                if (level==0) continue;
                Vec3d at=Vec3d.ofCenter(cell.pos());
                var target=replacing ? rebuilding : sources;
                if (at.squaredDistanceTo(search)<=28*28)
                    target.offer(search,at,level,new Lamp(cell.state(),at,cell.cut()==null ? -1L : cell.cut().mask()));
            }
            if (replacing && cursor==cells.size()) {
                var previous=sources;
                sources=rebuilding;
                rebuilding=previous;
                replacing=false;
            }
        }
        void emit(BlockBodyEntity body,float delta,LightCollector lights) {
            var predicted=BoardingClient.bodyView(body,delta);
            var rotation=predicted==null ? body.renderRotation(delta) : predicted.rotation();
            var base=predicted==null ? body.localPivot() : body.localCentre();
            var pivot=body.getLerpedPos(delta);
            var origin=predicted==null ? pivot : new Vec3d(predicted.position().x(),predicted.position().y(),predicted.position().z());
            for(int i=0;i<sources.size;i++) {
                Lamp lamp=sources.lamps[i];
                var q=lamp.position;
                var p=rotation.rotate(new Vec3(q.x-base.x(),q.y-base.y(),q.z-base.z()));
                lamp.emit(lights,origin.add(p.x(),p.y(),p.z()));
            }
        }
    }

    private static final class Candidates {
        final Lamp[] lamps;
        final double[] scores;
        int size;
        Candidates(int capacity) { lamps=new Lamp[capacity]; scores=new double[capacity]; }
        void reset() { Arrays.fill(lamps,null); size=0; }
        void offer(Vec3d eye,Vec3d pos,int level,Lamp lamp) {
            double d=eye.squaredDistanceTo(pos);
            if (d>28*28) return;
            double score=(level+5)/(16+d);
            if (size==lamps.length && score<=scores[size-1]) return;
            int i=Math.min(size,lamps.length-1);
            while (i>0 && scores[i-1]<score) {
                lamps[i]=lamps[i-1]; scores[i]=scores[i-1]; i--;
            }
            lamps[i]=lamp;
            scores[i]=score;
            if (size<lamps.length) size++;
        }
    }

    private static final class Lamp {
        final Vec3d position;
        final int rgb,level;
        boolean live=true;
        final float strength;
        Lamp(BlockState state,Vec3d position,long mask) {
            // Centre of the surviving quarter-voxels. Evaluate only the two selected lamps per tile.
            strength=(float)Math.sqrt(Long.bitCount(mask)/64.0);
            if (mask!=-1L && mask!=0) {
                int x=0,y=0,z=0;
                for (long bits=mask;bits!=0;bits&=bits-1) {
                    int i=Long.numberOfTrailingZeros(bits);
                    x+=i&3; y+=i>>4; z+=(i>>2)&3;
                }
                double step=.25/Long.bitCount(mask);
                position=position.add(x*step-.375,y*step-.375,z*step-.375);
            }
            this.position=position;
            level=state.getLuminance();
            if (state.getBlock() instanceof PortalPanelBlock) {
                rgb=switch(state.get(PortalPanelBlock.CHANNEL)) {
                    case 1 -> 0x398bff;
                    case 2 -> 0xff8028;
                    default -> 0xb965ff;
                };
            } else if (state.getBlock() instanceof ReactorCoreBlock) {
                rgb=switch (state.get(ReactorCoreBlock.STAGE)) {
                    case ReactorCycle.SHIP -> 0x35e7ff;
                    case ReactorCycle.STATION -> 0xc775ff;
                    case ReactorCycle.CRITICAL -> 0xff3348;
                    default -> 0xffae4a;
                };
            } else rgb=colour(Registries.BLOCK.getId(state.getBlock()).getPath());
        }
        void emit(LightCollector lights,Vec3d at) {
            lights.point(at,rgb,(4+level/3f)*(.5f+.5f*strength),(.4f+level/30f)*strength);
        }
    }

    static int colour(String path) {
        return switch (path) {
            case "soul_fire","soul_torch","soul_wall_torch","soul_lantern","soul_campfire" -> 0x44eaff;
            case "lava","lava_cauldron","magma_block","fire","campfire","furnace","blast_furnace","smoker" -> 0xff6121;
            case "redstone_torch","redstone_wall_torch","redstone_ore","deepslate_redstone_ore",
                    "laser_barrier","laser_turret","ship_laser","unstable_reactor" -> 0xff3348;
            case "sea_lantern","sea_pickle","verdant_froglight","checkpoint","enclave_herald" -> 0x67ffbf;
            case "end_rod","pearlescent_froglight","supporter_flare_light" -> 0xffe6fa;
            case "nether_portal","respawn_anchor","crying_obsidian","amethyst_cluster","portal_panel",
                    "charged_mirror","mirror_prism","subspace_vault","reactor_emitter" -> 0xb965ff;
            case "subspace_light","subspace_energy","gravity_torch","gravity_generator",
                    "ship_control_core","ship_thruster","plasma_turret","locator_core",
                    "locator_panel","locator_resonator","babel_terminal","babel_lift","babel_relay","reactor_stabilizer" -> 0x46caff;
            case "torch","wall_torch","lantern","candle","jack_o_lantern","glowstone",
                    "redstone_lamp","shroomlight","drill_rig","tunnel_drill_rig","reactor_coil" -> 0xffae4a;
            default -> 0xffdb94;
        };
    }
}
