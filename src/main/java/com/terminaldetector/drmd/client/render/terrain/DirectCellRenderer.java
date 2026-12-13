package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.presentation.PresentationProfile;
import com.terminaldetector.drmd.entity.ModBlockEntities;
import com.terminaldetector.drmd.forge.client.ForgeClient;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import com.terminaldetector.drmd.world.geometry.HybridOwnership;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraftforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4fc;

/** A cell has one owner for the entire lifetime of a chunk mesh. Only the BER switches by distance. */
final class DirectCellRenderer implements BlockEntityRenderer<CarvedBlockEntity> {
    // Inward winding: rasterize the exit point, even when the eye is inside a cavity.
    private static final int[] EXIT = {0,1,3,2, 4,6,7,5, 0,4,5,1, 2,3,7,6, 0,2,6,4, 1,5,7,3};
    private static volatile boolean enabled;
    private static boolean atlasFailed, fallbackReported, directFrame;

    private DirectCellRenderer(BlockEntityRendererFactory.Context context) {}

    static void register() {
        var mods = PlatformLoader.getInstance();
        if (!DescentConfig.voxelDirect || mods.isModLoaded("iris") || mods.isModLoaded("oculus")) return;
        ForgeClient.onModEvent(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerBlockEntityRenderer(ModBlockEntities.CARVED, DirectCellRenderer::new));
        CellLayer.register();
        WorldRenderEvents.START.register(ctx -> {
            if (OffscreenWorldView.busy()) return;
            directFrame = !atlasFailed && CellLayer.ready() && DescentConfig.hybridRender
                    && DescentConfig.presentationProfile == PresentationProfile.HYBRID_NATIVE
                    && !OptiFineBridge.mode().ownsTargets();
            if (directFrame) CellLayer.ATLAS.beginFrame(DescentConfig.voxelCachePages, DescentConfig.voxelPageBudget);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(DirectCellRenderer::reset));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> reset());
        enabled = true;
    }

    private static void reset() {
        CellLayer.ATLAS.close();
        directFrame = atlasFailed = fallbackReported = false;
    }

    // Called from both chunk workers and the render thread. Never consult the camera or page table here.
    static boolean owns(HybridTerrain.Data data, BlockState state) {
        return enabled && data != null && data.rigid() && data.mask() != 0 && data.mask() != MicroGrid.FULL
                && CarvedBlock.rigidMaterial(data.source()) && data.heat() == 0 && data.bores().isEmpty()
                && state.getFluidState().isEmpty();
    }

    private static int page(long mask, Matrix4fc pose) {
        if (!directFrame || !CellLayer.ready() || OffscreenWorldView.busy() || OptiFineBridge.shadowPass()
                || (pose.properties() & Matrix4fc.PROPERTY_TRANSLATION) == 0) return -1;
        float x = pose.m30() + .5f, y = pose.m31() + .5f, z = pose.m32() + .5f;
        int range = DescentConfig.voxelDirectRange;
        if (x*x + y*y + z*z > range*range) return -1;
        try {
            return CellLayer.ATLAS.acquire(mask);
        } catch (RuntimeException failed) {
            // Keep already queued pages alive until their draw calls have completed.
            uploadFailed(failed);
            return -1;
        }
    }

    static void uploadFailed(RuntimeException failure) {
        atlasFailed = true;
        directFrame = false;
        DescentMod.LOGGER.warn("HyRender page upload failed, retaining rigid meshes", failure);
    }

    @Override public void render(CarvedBlockEntity entity, float tickDelta, MatrixStack matrices,
                                 VertexConsumerProvider consumers, int light, int overlay) {
        var data = ForgeTerrainData.read(entity.getModelData());
        if (!owns(data, entity.getCachedState()) || HybridOwnership.virtualAssembly(entity.getWorld())) return;
        // Only geometry occupies a page. Identical holes in different masonry materials
        // share an upload while each instance keeps its own cube_all sprite in UV0/UV1.
        var sprite = MinecraftClient.getInstance().getBlockRenderManager().getModel(data.source()).getParticleSprite();
        var pose = matrices.peek().getPositionMatrix();
        int slot = page(data.mask(), pose);
        if (slot < 0) {
            RigidFallback.draw(data.mask(), matrices, consumers, light, overlay, sprite);
            if (!fallbackReported) {
                DescentMod.LOGGER.info("HyRender rigid mesh fallback at {}, direct frame={}, simple pose={}",
                        entity.getPos(), directFrame, (pose.properties() & Matrix4fc.PROPERTY_TRANSLATION) != 0);
                fallbackReported = true;
            }
            return;
        }
        var buffer = consumers.getBuffer(CellLayer.INSTANCE);
        int width = sprite.getContents().getWidth(), height = sprite.getContents().getHeight();
        // Rasterize only the occupied extent of thin remnants. The local coordinates
        // still refer to the original block, so DDA, UVs and depth share the mesh frame.
        int bounds = CellLayer.ATLAS.bounds(slot);
        for (int corner : EXIT) {
            float x = CellUploads.edge(bounds, 0, corner);
            float y = CellUploads.edge(bounds, 1, corner);
            float z = CellUploads.edge(bounds, 2, corner);
            buffer.vertex(pose, x, y, z).color(slot & 63, slot >> 6, 255, 255)
                    .texture(sprite.getMinU(), sprite.getMinV()).overlay(width, height)
                    .light(light).normal(x, y, z);
        }
    }

    @Override public int getRenderDistance() {
        return Math.max(128, MinecraftClient.getInstance().options.getClampedViewDistance() * 64);
    }
}
