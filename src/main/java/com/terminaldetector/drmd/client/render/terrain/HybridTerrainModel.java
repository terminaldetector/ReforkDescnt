package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.config.DescentConfig.CutView;
import com.terminaldetector.drmd.forge.client.model.ForgeModels;
import net.minecraft.client.render.WorldRenderer;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridOwnership;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.level.WorldModeAuthority;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.ThermalDrillCell;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Compile the shared collision surface into Forge chunk layers. No world reference escapes the bake. */
public final class HybridTerrainModel extends BakedModelWrapper<BakedModel> {
    private static final Direction[] DIRECTIONS = {Direction.DOWN, Direction.UP, Direction.NORTH,
            Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final int[] QUAD = {0,1,2,3}, TRIANGLE_A = {0,1,2}, TRIANGLE_B = {0,2,3};
    private static final int[] BACK_QUAD = {0,3,2,1}, BACK_A = {0,2,1}, BACK_B = {0,3,2};
    private enum Finish { MATERIAL, RELIEF, GLASS, LINING }
    private static final int STRIDE = VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL.getVertexSizeByte() / 4;
    private record Batch(ChunkRenderTypeSet layers, Map<RenderLayer, List<BakedQuad>> quads) {}
    private static final ModelProperty<Batch> GEOMETRY = new ModelProperty<>();
    private static final ModelData BURIED = ModelData.builder()
            .with(GEOMETRY, new Batch(ChunkRenderTypeSet.none(), Map.of())).build();

    private HybridTerrainModel(BakedModel delegate) {
        super(delegate);
    }

    public static void applyVoxelPreference(MinecraftClient client) {
        DirectCellRenderer.applyPreference(client);
    }

    public static net.minecraft.text.Text voxelStatus() {
        return DirectCellRenderer.status();
    }

    public static void register() {
        SeamUpdates.register();
        CutInspection.register();
        DirectCellRenderer.register();
        ForgeModels.onBake(event -> {
            TerrainPatches.clear();
            var models = event.getModels();
            // Only actual block-state variants. Never replace an inventory, partial or
            // kinetic model sharing the registry name of a block.
            for (var block : Registries.BLOCK) {
                boolean authored = block instanceof PortalPanelBlock || block instanceof CarvedBlock
                        || block instanceof OrganicBlock;
                if (!authored && !NaturalGeometry.modelCandidate(block)) continue;
                for (var state : block.getStateManager().getStates()) {
                    if (!authored && !NaturalGeometry.modelCandidate(state)) continue;
                    var id = BlockModels.getModelId(state);
                    var model = models.get(id);
                    if (model == null || model instanceof HybridTerrainModel) continue;
                    if (authored || HybridModelPolicy.standard(model.getClass())) {
                        models.put(id, new HybridTerrainModel(model));
                    }
                }
            }
        });
    }

    @Override
    public ModelData getModelData(BlockRenderView world, BlockPos pos, BlockState state, ModelData incoming) {
        var client = MinecraftClient.getInstance();
        HybridTerrain.Data data;
        if (state.getBlock() instanceof OrganicBlock organic) {
            data = new HybridTerrain.Data(organic.source(), MicroGrid.FULL, true);
        } else if (state.getBlock() instanceof CarvedBlock) {
            data = ForgeTerrainData.read(incoming);
            if (data == null) data = ForgeTerrainData.at(world, pos);
            if (data == null) return super.getModelData(world, pos, state, incoming);
            if (DirectCellRenderer.owns(data, state) && !HybridOwnership.virtualAssembly(world)) return BURIED;
        } else if (NaturalGeometry.applies(state) && !HybridOwnership.virtualAssembly(world)
                && !WorldModeAuthority.isVanilla(client.world)) {
            // A sealed cell cannot contribute to the surface. Avoid the 27-block snapshot underground.
            if (buried(world, pos)) return BURIED;
            data = new HybridTerrain.Data(state, MicroGrid.FULL, true);
        } else {
            return super.getModelData(world, pos, state, incoming);
        }

        if (data.mask() == 0) return BURIED;
        var snapshot = HybridTerrain.renderSnapshot(world, pos, data, client.world);
        var patch = TerrainPatches.lookup(snapshot);
        if (patch.faces().isEmpty()) return BURIED;
        if (state.getBlock() instanceof CarvedBlock && data.mask() != MicroGrid.FULL
                && !HybridOwnership.virtualAssembly(world)) {
            CutView view = CutInspection.at(pos);
            if (view != CutView.MATERIAL) return inspect(world, pos, incoming, data, snapshot, patch, view);
        }

        var source = data.source() == state ? originalModel : client.getBlockRenderManager().getModel(data.source());
        if (source instanceof HybridTerrainModel wrapper) source = wrapper.originalModel;
        var extra = source.getModelData(world, pos, data.source(), incoming);
        var random = Random.create(data.source().getRenderingSeed(pos));
        var layers = source.getRenderTypes(data.source(), random, extra);
        var iterator = layers.iterator();
        if (!iterator.hasNext()) return BURIED;
        HybridLighting lighting=null;
        if (DescentConfig.hybridRender && data.organic() && data.heat()==0 && data.mask()==MicroGrid.FULL) {
            var probe = new BlockPos.Mutable();
            lighting = new HybridLighting((x,y,z) -> WorldRenderer.getLightmapCoordinates(world,
                    probe.set(pos.getX()+x,pos.getY()+y,pos.getZ()+z)));
        }
        var base = iterator.next();
        var baseQuads = bake(world, pos, data, patch, source, extra, base, random, true, lighting);
        Map<RenderLayer, List<BakedQuad>> batches;
        if (!iterator.hasNext()) {
            batches = Map.of(base, baseQuads);
        } else {
            var all = new LinkedHashMap<RenderLayer, List<BakedQuad>>();
            all.put(base, baseQuads);
            while (iterator.hasNext()) {
                var layer = iterator.next();
                all.put(layer, bake(world, pos, data, patch, source, extra, layer, random, false, lighting));
            }
            batches = java.util.Collections.unmodifiableMap(all);
        }
        return incoming.derive().with(GEOMETRY, new Batch(layers, batches)).build();
    }

    private static ModelData inspect(BlockRenderView world, BlockPos pos, ModelData incoming,
                                     HybridTerrain.Data data, HybridMesh.Neighbourhood snapshot,
                                     TerrainPatches.Patch patch, CutView view) {
        var white = MinecraftClient.getInstance().getBlockRenderManager().getModel(Blocks.WHITE_CONCRETE.getDefaultState());
        var probe = new BlockPos.Mutable();
        var lighting = new HybridLighting((x,y,z) -> WorldRenderer.getLightmapCoordinates(world,
                probe.set(pos.getX()+x, pos.getY()+y, pos.getZ()+z)));
        // Replace all original layers, including tinted overlays and inner substrates.
        var solid = RenderLayer.getSolid();
        if (view == CutView.RELIEF) {
            var quads = inspectionFaces(patch.faces(), data, white, lighting, Finish.RELIEF);
            return incoming.derive().with(GEOMETRY, new Batch(ChunkRenderTypeSet.of(solid), Map.of(solid, quads))).build();
        }
        var glass = RenderLayer.getTranslucent();
        var front = inspectionFaces(patch.faces(), data, white, lighting, Finish.GLASS);
        var lining = inspectionFaces(CutInspection.lining(snapshot), data, white, lighting, Finish.LINING);
        return incoming.derive().with(GEOMETRY, new Batch(ChunkRenderTypeSet.of(solid, glass),
                Map.of(solid, lining, glass, front))).build();
    }

    private static List<BakedQuad> inspectionFaces(List<HybridMesh.Face> faces, HybridTerrain.Data data,
                                                   BakedModel white, HybridLighting light, Finish finish) {
        boolean back = finish == Finish.LINING;
        int colour = ThermalDrillCell.tint(back ? 0x527c9b : finish == Finish.GLASS ? 0x74f0ff : 0xd2dce4, data.heat());
        int emission = data.heat() > 0 ? 0x00f000f0 : data.source().getLuminance() << 4;
        var out = new ArrayList<BakedQuad>(faces.size() * (data.rigid() ? 1 : 2));
        for (var face : faces) {
            if (data.rigid()) {
                emit(out, face, back ? BACK_QUAD : QUAD, null, colour, white, null, emission, light, null, null, finish);
            } else {
                emit(out, face, back ? BACK_A : TRIANGLE_A, null, colour, white, null, emission, light, null, null, finish);
                emit(out, face, back ? BACK_B : TRIANGLE_B, null, colour, white, null, emission, light, null, null, finish);
            }
        }
        return List.copyOf(out);
    }

    private static boolean buried(BlockRenderView world, BlockPos pos) {
        var neighbour = new BlockPos.Mutable();
        for (Direction side : DIRECTIONS) {
            neighbour.set(pos, side);
            var state = world.getBlockState(neighbour);
            if (state.getBlock() instanceof CarvedBlock || state.getBlock() instanceof OrganicBlock
                    || HybridOwnership.dynamic(state)) return false;
            if (NaturalGeometry.applies(state) ? !state.isOpaque() : !state.isOpaqueFullCube(world, neighbour)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean useAmbientOcclusion(BlockState state, RenderLayer layer) {
        // Vanilla AO probes the interior of the original cube on inset slopes.
        if (DescentConfig.hybridRender && state != null && (state.getBlock() instanceof OrganicBlock
                || NaturalGeometry.applies(state) && !WorldModeAuthority.isVanilla(MinecraftClient.getInstance().world)))
            return false;
        return super.useAmbientOcclusion(state, layer);
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, Random random, ModelData data) {
        var batch = data.get(GEOMETRY);
        return batch == null ? super.getRenderTypes(state, random, data) : batch.layers();
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, Random random, ModelData data, RenderLayer layer) {
        if (state != null && state.getBlock() instanceof PortalPanelBlock) {
            return side == null ? panel(state, random, data, layer) : List.of();
        }
        var batch = data.get(GEOMETRY);
        if (batch == null) return super.getQuads(state, side, random, data, layer);
        // Every smoothed face has already been culled against the true shape of its neighbours.
        if (side != null) return List.of();
        if (layer != null) return batch.quads().getOrDefault(layer, List.of());
        if (batch.quads().isEmpty()) return List.of();
        if (batch.quads().size() == 1) return batch.quads().values().iterator().next();
        return batch.quads().values().stream().flatMap(List::stream).toList();
    }

    private List<BakedQuad> panel(BlockState state, Random random, ModelData data, RenderLayer layer) {
        var out = new ArrayList<BakedQuad>();
        int normal = state.get(PortalPanelBlock.FACING).getAxis().ordinal();
        boolean luminous=state.get(PortalPanelBlock.CHANNEL)!=0;
        float span=(float)(2 * PortalPanelBlock.span(state));
        for (int index = 0; index <= DIRECTIONS.length; index++) {
            var side = index == DIRECTIONS.length ? null : DIRECTIONS[index];
            for (var quad : super.getQuads(state, side, random, data, layer)) {
                int[] packed = quad.getVertexData().clone();
                for (int i = 0; i < 4; i++) for (int axis = 0; axis < 3; axis++) {
                    if (axis == normal) continue;
                    int offset = i * (packed.length / 4) + axis;
                    float p = Float.intBitsToFloat(packed[offset]);
                    packed[offset] = Float.floatToRawIntBits(.5f + (p - .5f) * span);
                }
                if(luminous)for(int i=0;i<4;i++)packed[i*(packed.length/4)+6]=0x00f000f0;
                out.add(new BakedQuad(packed, quad.getColorIndex(), quad.getFace(), quad.getSprite(),
                        !luminous && quad.hasShade(), !luminous && quad.hasAmbientOcclusion()));
            }
        }
        return out;
    }

    private static List<BakedQuad> bake(BlockRenderView world, BlockPos pos, HybridTerrain.Data data,
                                        TerrainPatches.Patch patch, BakedModel source, ModelData extra,
                                        RenderLayer layer, Random random, boolean baseLayer, HybridLighting lighting) {
        var faces = patch.faces();
        // The carrier state itself is dark. Retain the source material's block light on exposed cut faces.
        int emission = data.heat() > 0 ? 0x00f000f0 : data.source().getLuminance() << 4;
        long seed = data.source().getRenderingSeed(pos);
        random.setSeed(seed);
        var unculled = source.getQuads(data.source(), null, random, extra, layer);
        // A rigid patch is exactly planar, including around holes. Preserve the
        // source UVs and flat normals in one quad instead of two padded triangles.
        boolean triangulate = !data.rigid() && (data.organic() || data.mask() != MicroGrid.FULL);
        // Only combine fully lit natural patches. For ordinary AO, the renderer may
        // compute different brightness from the bounds of each padded triangle.
        boolean pack = lighting != null && data.bores().isEmpty();
        var out = new ArrayList<BakedQuad>(faces.size() * (triangulate ? 2 : 1));
        var client = MinecraftClient.getInstance();
        // HybridMesh groups faces by direction. Resolve template quads only for visible sides.
        int last = -1;
        var templates = new ArrayList<BakedQuad>(2);
        int[] colours = new int[2];
        var inner = data.rigid() && data.mask() != MicroGrid.FULL ? CutSurface.inner(data.source()) : null;
        int lastTint = -1, lastColour = -1;
        for (int faceIndex = 0; faceIndex < faces.size(); faceIndex++) {
            var face = faces.get(faceIndex);
            if (face.direction() != last) {
                last = face.direction();
                var direction = DIRECTIONS[last];
                random.setSeed(seed);
                templates.clear();
                // A one-block grass-to-grass ramp carries the turf over the former
                // vertical face. Actual cliffs and snow keep their side material.
                if (lighting != null && last >= 2 && data.source() == Blocks.GRASS_BLOCK.getDefaultState()
                        && world.getBlockState(pos.offset(direction).down()) == data.source()) {
                    templates.addAll(source.getQuads(data.source(), Direction.UP, random, extra, layer));
                    random.setSeed(seed);
                }
                if (templates.isEmpty()) {
                    templates.addAll(source.getQuads(data.source(), direction, random, extra, layer));
                    for (var quad : unculled) if (quad.getFace() == direction) templates.add(quad);
                }
                if (templates.isEmpty() && baseLayer) templates.add(null);
                // Tint lookup may sample an entire biome blend radius. Fragments on
                // the same side share the source block, template, position and heat.
                if (templates.size()>colours.length) colours=new int[templates.size()];
                for (int i=0;i<templates.size();i++) {
                    var template=templates.get(i);
                    int tintIndex = template != null && template.hasColor() ? template.getColorIndex() : -1;
                    if (tintIndex >= 0 && tintIndex != lastTint) {
                        lastColour = client.getBlockColors().getColor(data.source(),world,pos,tintIndex);
                        lastTint = tintIndex;
                    }
                    colours[i]=ThermalDrillCell.tint(tintIndex < 0 ? -1 : lastColour,data.heat());
                }
            }
            if (templates.isEmpty()) continue;
            var substrate = inner != null && CutSurface.interior(face) ? inner : null;
            var facet = pack && triangulate ? patch.at(faceIndex) : null;
            boolean split = facet != null ? facet.split() : triangulate && !(pack &&
                    (HybridLighting.canPackQuad(face) || HybridLighting.sharesSmoothDiagonal(face)));
            for (int index=0;index<templates.size();index++) {
                var template=templates.get(index);
                int colour=colours[index];
                if (split) {
                    var first = emit(out, face, TRIANGLE_A, template, colour, source, substrate, emission, lighting, facet, null, Finish.MATERIAL);
                    emit(out, face, TRIANGLE_B, template, colour, source, substrate, emission, lighting, facet, first, Finish.MATERIAL);
                } else {
                    emit(out, face, QUAD, template, colour, source, substrate, emission, lighting, facet, null, Finish.MATERIAL);
                }
            }
        }
        return out.size() == 1 ? List.of(out.getFirst()) : List.copyOf(out);
    }

    private static int[] emit(List<BakedQuad> out, HybridMesh.Face face, int[] order, BakedQuad template,
                              int colour, BakedModel source, net.minecraft.client.texture.Sprite substrate, int emission, HybridLighting lighting,
                              HybridLighting.Facet facet, int[] firstTriangle, Finish finish) {
        double nx = 0, ny = 0, nz = 0, length = 0;
        if (facet == null) {
            var a = face.vertices().get(order[0]).position();
            var b = face.vertices().get(order[1]).position();
            var c = face.vertices().get(order[2]).position();
            double ux = b.x()-a.x(), uy = b.y()-a.y(), uz = b.z()-a.z();
            double vx = c.x()-a.x(), vy = c.y()-a.y(), vz = c.z()-a.z();
            nx = uy*vz-uz*vy;
            ny = uz*vx-ux*vz;
            nz = ux*vy-uy*vx;
            length = Math.sqrt(nx*nx + ny*ny + nz*nz);
            if (length < 1e-10) return null;
        }
        int facetOffset = order == TRIANGLE_B ? 3 : 0;
        var outer = template != null ? template.getSprite() : source.getParticleSprite();
        var sprite = substrate != null ? substrate : outer;
        var uv = TerrainUv.of(face.direction(), template != null && template.getFace() == Direction.UP);
        int[] original = template == null ? null : template.getVertexData();
        int stride = original == null ? 0 : original.length / 4;
        int[] packed = new int[STRIDE * 4];
        int count=order.length;
        for (int i = 0; i < count; i++) {
            var vertex = face.vertices().get(order[i]);
            int offset = i * STRIDE;
            int rgb;
            if (facet != null) {
                rgb = facet.tint(colour, facetOffset + i);
                packed[offset+7] = facet.normal(facetOffset + i);
            } else {
                var n = vertex.normal();
                boolean smooth = n.x()*nx + n.y()*ny + n.z()*nz > length * .15;
                double ax=smooth?n.x():nx/length, ay=smooth?n.y():ny/length, az=smooth?n.z():nz/length;
                rgb = lighting==null ? colour : HybridLighting.shade(colour,ax,ay,az);
                packed[offset+7] = HybridLighting.packNormal(ax,ay,az);
            }
            packed[offset+3] = Integer.reverseBytes((rgb << 8) | (finish == Finish.GLASS ? 120 : 255));
            if (firstTriangle != null && i < 2) {
                // Triangle 0,2,3 reuses the position, atlas coordinates and lightmap
                // of 0,1,2. Keep its own normal and directional shade across a bend.
                HybridLighting.copyDiagonal(firstTriangle, packed, i, STRIDE);
                continue;
            }
            var p = vertex.position();
            var t = vertex.texturePosition();
            // Inset only the lining's contact edges to avoid fighting adjacent block faces.
            boolean back = finish == Finish.LINING;
            packed[offset] = Float.floatToRawIntBits((float)(p.x() + (back ? inset(t.x()) : 0)));
            packed[offset+1] = Float.floatToRawIntBits((float)(p.y() + (back ? inset(t.y()) : 0)));
            packed[offset+2] = Float.floatToRawIntBits((float)(p.z() + (back ? inset(t.z()) : 0)));
            double u = uv.u(t), v = uv.v(t);
            double texU = 0, texV = 0;
            if (finish != Finish.MATERIAL) {
                texU = sprite.getFrameU(.5f);
                texV = sprite.getFrameV(.5f);
            } else if (original != null) {
                // Retain the source model's rotations and atlas bounds.
                for (int j = 0; j < 4; j++) {
                    double ju = Float.intBitsToFloat(original[j*stride + uv.uAxis]);
                    double jv = Float.intBitsToFloat(original[j*stride + uv.vAxis]);
                    double weight = (ju > .5 ? u : 1-u) * (jv > .5 ? v : 1-v);
                    texU += weight * Float.intBitsToFloat(original[j*stride+4]);
                    texV += weight * Float.intBitsToFloat(original[j*stride+5]);
                }
                if (substrate != null) {
                    // Retain rotated template UVs, changing only the atlas rectangle.
                    texU = sprite.getFrameU(outer.getFrameFromU((float)texU));
                    texV = sprite.getFrameV(outer.getFrameFromV((float)texV));
                }
            } else {
                // No model template. Match the rigid shader's cube projection and atlas inset.
                int side = face.direction();
                float edge = sprite.getAnimationFrameDelta() * .5f;
                float span = 1 - 2 * edge;
                texU = sprite.getFrameU(edge + (float)(side == 2 || side == 5 ? 1-u : u) * span);
                texV = sprite.getFrameV(edge + (float)(side == 1 ? v : 1-v) * span);
            }
            packed[offset+4] = Float.floatToRawIntBits((float)texU);
            packed[offset+5] = Float.floatToRawIntBits((float)texV);
            int ambient = lighting==null ? 0 : lighting.light(t);
            packed[offset+6] = (ambient & 0xffff0000) | (emission & 0xffff0000)
                    | Math.max(ambient & 255, emission & 255);
        }
        // BakedQuad stores a triangle with its final vertex repeated.
        if (count==3) System.arraycopy(packed,2*STRIDE,packed,3*STRIDE,STRIDE);
        Direction side = DIRECTIONS[face.direction()];
        if (finish == Finish.LINING) side = side.getOpposite();
        out.add(new BakedQuad(packed, -1, side, sprite, emission==0 && lighting==null, emission==0 && lighting==null));
        return packed;
    }

    private static double inset(double lattice) {
        return lattice == 0 ? .001 : lattice == 1 ? -.001 : 0;
    }
}
