package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.level.WorldModeAuthority;

import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Chunk-batched damage/organic geometry. No per-frame BER or live block-entity reads. */
public final class HybridTerrainModel extends ForwardingBakedModel {
    private static final Identifier MODEL = Identifier.of("drmd", "block/carved");
    private static final Direction[] DIRECTIONS={Direction.DOWN,Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};
    private static final int[] QUAD={0,1,2,3}, TRIANGLE_A={0,1,2,2}, TRIANGLE_B={0,2,3,3};
    private HybridTerrainModel(BakedModel delegate) { super(delegate); }

    public static void register() {
        CarvedWaterRendering.register();
        ModelLoadingPlugin.register(plugin -> plugin.modifyModelAfterBake().register((model,context) ->
            model != null && !(model instanceof HybridTerrainModel) && manages(context.resourceId(), context.topLevelId())
                ? new HybridTerrainModel(model) : model));
    }
    private static boolean manages(Identifier resource, ModelIdentifier topLevel) {
        if (MODEL.equals(resource) || resource != null && resource.getNamespace().equals("drmd")
                && resource.getPath().startsWith("block/organic_")) return true;
        if (topLevel == null || topLevel.getVariant().equals(ModelIdentifier.INVENTORY_VARIANT)) return false;
        var id = topLevel.id();
        // Third-party block tags can arrive after models bake on a multiplayer client.
        if (!id.getNamespace().equals("minecraft") && !id.getNamespace().equals("drmd")) return true;
        var block = Registries.BLOCK.get(id);
        return block instanceof PortalPanelBlock || block instanceof CarvedBlock || block instanceof OrganicBlock
                || block instanceof LeavesBlock || block instanceof PillarBlock || NaturalGeometry.applies(block.getDefaultState());
    }

    @Override public boolean isVanillaAdapter() { return false; }
    @Override public boolean isBuiltin() { return false; }
    @Override public boolean useAmbientOcclusion() { return true; }

    @Override
    public void emitBlockQuads(BlockRenderView world, BlockState state, BlockPos pos,
            Supplier<Random> random, RenderContext context) {
        if(state.getBlock() instanceof PortalPanelBlock) {
            var axis=state.get(PortalPanelBlock.FACING).getAxis();
            context.pushTransform(quad->{
                for(int i=0;i<4;i++)quad.pos(i,
                    axis==Direction.Axis.X?quad.x(i):.5f+(quad.x(i)-.5f)*4,
                    axis==Direction.Axis.Y?quad.y(i):.5f+(quad.y(i)-.5f)*4,
                    axis==Direction.Axis.Z?quad.z(i):.5f+(quad.z(i)-.5f)*4);
                quad.cullFace(null);return true;
            });
            super.emitBlockQuads(world,state,pos,random,context);context.popTransform();return;
        }
        Object attachment = state.getBlock() instanceof CarvedBlock
                ? world.getBlockEntityRenderData(pos) : null;
        var client=MinecraftClient.getInstance();
        boolean natural=NaturalGeometry.applies(state) && !WorldModeAuthority.isVanilla(client.world);
        if(!natural && !(state.getBlock() instanceof OrganicBlock)
                && !(attachment instanceof HybridTerrain.Data)) {
            super.emitBlockQuads(world,state,pos,random,context);return;
        }
        HybridTerrain.Data data=state.getBlock() instanceof OrganicBlock organic ?
            new HybridTerrain.Data(organic.source(),MicroGrid.FULL,true) : attachment instanceof HybridTerrain.Data d ? d :
            new HybridTerrain.Data(state,MicroGrid.FULL,natural);
        if (data.mask()==0) return;
        var faces = new HybridMesh(HybridTerrain.snapshot(world, pos, data)).faces();
        if (faces.isEmpty()) return;
        BakedModel source=client.getBlockRenderManager().getModel(data.source());
        var renderer=RendererAccess.INSTANCE.getRenderer();
        if (renderer==null) throw new IllegalStateException("DRMD hybrid terrain requires Fabric Renderer API support");
        RenderMaterial material=renderer.materialFinder()
            .blendMode(BlendMode.fromRenderLayer(RenderLayers.getBlockLayer(data.source())))
            .disableColorIndex(true).emissive(data.heat()>0).find();
        List<List<BakedQuad>> templates=new ArrayList<>(6);
        long seed=data.source().getRenderingSeed(pos);
        var modelRandom = Random.create(seed);
        var unculled = source.getQuads(data.source(), null, modelRandom);
        for (Direction direction : DIRECTIONS) {
            modelRandom.setSeed(seed);
            var quads = source.getQuads(data.source(), direction, modelRandom);
            if (unculled.isEmpty()) {
                templates.add(quads);
                continue;
            }
            var combined = new ArrayList<>(quads);
            for (var quad : unculled) if (quad.getFace()==direction) combined.add(quad);
            templates.add(combined);
        }
        QuadEmitter emitter=context.getEmitter();
        for (var face : faces) {
            var quads=templates.get(face.direction());
            if (quads.isEmpty()) {
                if (data.organic() || data.mask()!=MicroGrid.FULL) {
                    emit(emitter,face,TRIANGLE_A,null,material,com.terminaldetector.drmd.world.micro.ThermalDrillCell.tint(-1,data.heat()),source);
                    emit(emitter,face,TRIANGLE_B,null,material,com.terminaldetector.drmd.world.micro.ThermalDrillCell.tint(-1,data.heat()),source);
                } else emit(emitter,face,QUAD,null,material,com.terminaldetector.drmd.world.micro.ThermalDrillCell.tint(-1,data.heat()),source);
            } else for (var template:quads) {
                int colour=template.hasColor() ? client.getBlockColors().getColor(data.source(),world,pos,template.getColorIndex()) : -1;
                colour=com.terminaldetector.drmd.world.micro.ThermalDrillCell.tint(colour,data.heat());
                if (data.organic() || data.mask()!=MicroGrid.FULL) {
                    emit(emitter,face,TRIANGLE_A,template,material,colour,source);
                    emit(emitter,face,TRIANGLE_B,template,material,colour,source);
                } else emit(emitter,face,QUAD,template,material,colour,source);
            }
        }
    }

    private static void emit(QuadEmitter out, HybridMesh.Face face, int[] order, BakedQuad template,
            RenderMaterial material, int colour, BakedModel source) {
        var a=face.vertices().get(order[0]).position();
        var b=face.vertices().get(order[1]).position();
        var c=face.vertices().get(order[2]).position();
        double ux=b.x()-a.x(),uy=b.y()-a.y(),uz=b.z()-a.z();
        double vx=c.x()-a.x(),vy=c.y()-a.y(),vz=c.z()-a.z();
        double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
        double length=Math.sqrt(nx*nx+ny*ny+nz*nz);
        if (length<1e-10) return;
        out.material(material).cullFace(null).nominalFace(DIRECTIONS[face.direction()]).colorIndex(-1);
        for (int i=0;i<4;i++) {
            var vertex=face.vertices().get(order[i]); var p=vertex.position(); var t=vertex.texturePosition();
            out.pos(i,(float)p.x(),(float)p.y(),(float)p.z());
            var n = vertex.normal();
            if (n.x()*nx + n.y()*ny + n.z()*nz > length * .15) {
                out.normal(i,(float)n.x(),(float)n.y(),(float)n.z());
            } else {
                out.normal(i,(float)(nx/length),(float)(ny/length),(float)(nz/length));
            }
            out.color(i,0xff000000 | colour);
            if (template!=null) {
                // Original face UVs preserve texture phase across neighbouring fragments.
                int[] packed=template.getVertexData(); int stride=packed.length/4;
                double s=face.direction()<4?t.x():t.z(),v=face.direction()<2?t.z():t.y();
                double texU=0,texV=0;
                for (int j=0;j<4;j++) {
                    double js=Float.intBitsToFloat(packed[j*stride+(face.direction()<4?0:2)]);
                    double jv=Float.intBitsToFloat(packed[j*stride+(face.direction()<2?2:1)]);
                    double weight=(js>.5?s:1-s)*(jv>.5?v:1-v);
                    texU+=weight*Float.intBitsToFloat(packed[j*stride+4]);
                    texV+=weight*Float.intBitsToFloat(packed[j*stride+5]);
                }
                out.uv(i,(float)texU,(float)texV);
            } else {
                var sprite=source.getParticleSprite();
                double u=face.direction()<4?t.x():t.z(),v=face.direction()<2?t.z():1-t.y();
                out.uv(i,(float)(sprite.getMinU()+u*(sprite.getMaxU()-sprite.getMinU())),
                    (float)(sprite.getMinV()+v*(sprite.getMaxV()-sprite.getMinV())));
            }
        }
        out.emit();
    }
}
