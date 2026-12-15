package com.terminaldetector.drmd.client.render.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.config.DescentConfig.VoxelMode;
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
import com.terminaldetector.drmd.world.geometry.SurfaceMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.TagKey;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import org.joml.Matrix4fc;

import java.util.HashSet;
import java.util.Set;

/** A cell has one owner for the entire lifetime of a chunk mesh. Only the BER switches by distance. */
final class DirectCellRenderer implements BlockEntityRenderer<CarvedBlockEntity> {
    private final CellView view = new CellView();
    private static volatile VoxelMode active = VoxelMode.POLYGONS;
    private static boolean registered, hybrid;
    private static MaterialTags tags;
    private static int direct, fallback;
    private static boolean atlasFailed, fallbackReported, directFrame;

    private DirectCellRenderer(BlockEntityRendererFactory.Context context) {}

    static void register() {
        if (registered) return;
        hybrid = DescentConfig.hybridRender;
        // Even external renderers compile the polygon surface from the synced sculptable tag.
        MinecraftForge.EVENT_BUS.addListener((TagsUpdatedEvent event) -> {
            if (event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.CLIENT_PACKET_RECEIVED) return;
            var client = MinecraftClient.getInstance();
            client.execute(() -> refreshMaterials(client));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            tags = null;
            if (registered) reset();
        }));
        var mods = PlatformLoader.getInstance();
        if (mods.isModLoaded("iris") || mods.isModLoaded("oculus")) return;
        registered = true;
        ForgeClient.onModEvent(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerBlockEntityRenderer(ModBlockEntities.CARVED, DirectCellRenderer::new));
        CellLayer.register();
        WorldRenderEvents.START.register(ctx -> {
            if (OffscreenWorldView.busy()) return;
            direct = fallback = 0;
            directFrame = active != VoxelMode.POLYGONS && !atlasFailed && CellLayer.ready()
                    && !OptiFineBridge.mode().ownsTargets();
            if (directFrame) CellLayer.ATLAS.beginFrame(DescentConfig.voxelCachePages, DescentConfig.voxelPageBudget);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> reset());
        active = effectiveMode();
    }

    /** Compare membership, not the mutable registry wrappers which survive /reload. */
    private record MaterialTags(Set<Block> sculptable, Set<Block> direct) {
        private static Set<Block> members(TagKey<Block> tag) {
            var members = new HashSet<Block>();
            for (var entry : Registries.BLOCK.iterateEntries(tag)) members.add(entry.value());
            return Set.copyOf(members);
        }
    }

    private static void refreshMaterials(MinecraftClient client) {
        MaterialTags previous = tags;
        tags = new MaterialTags(MaterialTags.members(SurfaceMaterials.SCULPTABLE),
                MaterialTags.members(SurfaceMaterials.DIRECT_VOXEL));
        if (client.world == null) return;
        if (previous == null || !tags.sculptable.equals(previous.sculptable)
                || active == VoxelMode.AUTO && !tags.direct.equals(previous.direct)) {
            // Discard old chunk batches and BER lists together when their owners change.
            client.worldRenderer.reload();
        }
    }

    private static VoxelMode effectiveMode() {
        return registered && DescentConfig.hybridRender && CutInspection.directAllowed()
                && DescentConfig.presentationProfile == PresentationProfile.HYBRID_NATIVE
                ? DescentConfig.voxelMode : VoxelMode.POLYGONS;
    }

    /** Publish the effective mode to workers when applying graphics preferences.
     * Reload discards the old compiled sections (including their BER lists).
     * Range and atlas budgets never invalidate the chunk mesh. */
    static void applyPreference(MinecraftClient client) {
        boolean changed = CutInspection.applyMode(client);
        VoxelMode next = effectiveMode();
        if (!changed && active == next && hybrid == DescentConfig.hybridRender) return;
        active = next;
        hybrid = DescentConfig.hybridRender;
        if (registered) reset();
        if (client != null && client.world != null) client.worldRenderer.reload();
    }

    static net.minecraft.text.Text status() {
        if (!CutInspection.directAllowed()) return net.minecraft.text.Text.translatable("options.drmd.voxel_direct.cuts");
        if (DescentConfig.voxelMode == VoxelMode.POLYGONS) return net.minecraft.text.Text.translatable("options.drmd.voxel_direct.mesh");
        if (!registered || OptiFineBridge.mode().ownsTargets()) return net.minecraft.text.Text.translatable("options.drmd.voxel_direct.external");
        if (active == VoxelMode.POLYGONS) return net.minecraft.text.Text.translatable("options.drmd.voxel_direct.native");
        return net.minecraft.text.Text.translatable("options.drmd.voxel_direct.stats",
                direct, fallback, CellLayer.ATLAS.size(), DescentConfig.voxelCachePages,
                CellLayer.ATLAS.uploads(), DescentConfig.voxelPageBudget);
    }

    private static void reset() {
        direct = fallback = 0;
        CellLayer.ATLAS.close();
        directFrame = atlasFailed = fallbackReported = false;
    }

    // Called from both chunk workers and the render thread. Never consult the camera or page table here.
    static boolean owns(HybridTerrain.Data data, BlockState state) {
        VoxelMode mode = active;
        return mode != VoxelMode.POLYGONS && data != null && data.rigid() && data.mask() != 0 && data.mask() != MicroGrid.FULL
                && CarvedBlock.rigidMaterial(data.source()) && data.heat() == 0 && data.bores().isEmpty()
                && state.getFluidState().isEmpty() && (mode == VoxelMode.ALL || SurfaceMaterials.directVoxel(data.source()));
    }

    private static boolean ordinaryView(Matrix4fc pose) {
        return directFrame && CellLayer.ready() && !OffscreenWorldView.busy() && !OptiFineBridge.shadowPass()
                && (pose.properties() & Matrix4fc.PROPERTY_TRANSLATION) != 0;
    }

    private static int page(long mask, Matrix4fc pose) {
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
        var inner = CutSurface.inner(data.source());
        light = (light & ~255) | Math.max(light & 255, data.source().getLuminance() << 4);
        var pose = matrices.peek().getPositionMatrix();
        boolean ordinary = ordinaryView(pose);
        int slot = ordinary && CutSurface.fits(sprite, inner) && view.perspectiveEye(RenderSystem.getProjectionMatrix(),
                RenderSystem.getModelViewMatrix()) != null ? page(data.mask(), pose) : -1;
        int bounds = slot < 0 ? 0x404040 : CellLayer.ATLAS.bounds(slot);
        int faces = ordinary ? view.faces(RenderSystem.getProjectionMatrix(), RenderSystem.getModelViewMatrix(),
                pose, bounds, slot >= 0) : CellView.ALL;
        if (slot < 0) {
            if (!OffscreenWorldView.busy()) fallback++;
            RigidFallback.draw(data.mask(), matrices, consumers, light, overlay, sprite, inner, faces);
            if (!fallbackReported) {
                DescentMod.LOGGER.info("HyRender rigid mesh fallback at {}, direct frame={}, simple pose={}",
                        entity.getPos(), directFrame, (pose.properties() & Matrix4fc.PROPERTY_TRANSLATION) != 0);
                fallbackReported = true;
            }
            return;
        }
        direct++;
        var buffer = consumers.getBuffer(CellLayer.INSTANCE);
        int width = sprite.getContents().getWidth(), height = sprite.getContents().getHeight();
        int blue = inner == null ? 255 : width - 1, alpha = inner == null ? 255 : height - 1;
        int u = inner == null ? width : inner.getX(), v = inner == null ? height : inner.getY();
        // Rasterize only the occupied extent of thin remnants. The local coordinates
        // still refer to the original block, so DDA, UVs and depth share the mesh frame.
        for (; faces != 0; faces &= faces - 1) {
            int first = Integer.numberOfTrailingZeros(faces) * 4;
            for (int i = first; i < first + 4; i++) {
                int corner = CellView.EXIT[i];
                float x = CellUploads.edge(bounds, 0, corner);
                float y = CellUploads.edge(bounds, 1, corner);
                float z = CellUploads.edge(bounds, 2, corner);
                buffer.vertex(pose.m30() + x, pose.m31() + y, pose.m32() + z).color(slot & 63, slot >> 6, blue, alpha)
                        .texture(sprite.getMinU(), sprite.getMinV()).overlay(u, v)
                        .light(light).normal(x, y, z);
            }
        }
    }

    @Override public int getRenderDistance() {
        return Math.max(128, MinecraftClient.getInstance().options.getClampedViewDistance() * 64);
    }
}
