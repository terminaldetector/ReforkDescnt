package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.config.DescentConfig.CutView;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Only the client thread inspects the crosshair. Chunk workers see immutable positions. */
final class CutInspection {
    private static volatile CutView mode = CutView.MATERIAL;
    private static volatile BlockPos selected;
    private static BlockPos candidate;
    private static RegistryKey<World> dimension;

    private CutInspection() {}

    static void register() {
        applyMode(MinecraftClient.getInstance());
        ClientTickEvents.END_CLIENT_TICK.register(CutInspection::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(CutInspection::clear));
    }

    private static void clear() {
        selected = candidate = null;
        dimension = null;
    }

    private static CutView effective(MinecraftClient client) {
        var view = DescentConfig.cutView;
        if (view == CutView.GHOST && (client == null || client.player == null
                || !(client.player.isCreative() || client.player.isSpectator()))) return CutView.MATERIAL;
        return view;
    }

    static boolean applyMode(MinecraftClient client) {
        CutView next = effective(client);
        if (mode == next) return false;
        clear();
        mode = next;
        return true;
    }

    static boolean directAllowed() {
        return mode == CutView.MATERIAL;
    }

    static CutView at(BlockPos pos) {
        CutView current = mode;
        return current == CutView.GHOST && !pos.equals(selected) ? CutView.MATERIAL : current;
    }

    private static BlockPos target(MinecraftClient client) {
        if (client.player == null || client.getCameraEntity() != client.player
                || !(client.crosshairTarget instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || hit.isInsideBlock()
                || hit.getPos().squaredDistanceTo(client.player.getEyePos()) > 49) return null;
        BlockPos pos = hit.getBlockPos();
        return client.world.getBlockState(pos).getBlock() instanceof CarvedBlock ? pos.toImmutable() : null;
    }

    private static void tick(MinecraftClient client) {
        // Revoke inspection on a game-mode change, even if the settings screen never opens.
        if (effective(client) != mode) DirectCellRenderer.applyPreference(client);
        if (mode != CutView.GHOST || client.world == null) return;
        if (dimension != client.world.getRegistryKey()) {
            clear();
            dimension = client.world.getRegistryKey();
        }
        BlockPos next = target(client);
        // Require two stable ticks before requesting a translucent bake. Revoke immediately.
        BlockPos old = selected;
        selected = Objects.equals(next, candidate) ? next : null;
        candidate = next;
        if (Objects.equals(old, selected)) return;
        if (old != null) redraw(client, old);
        if (selected != null) redraw(client, selected);
    }

    private static void redraw(MinecraftClient client, BlockPos pos) {
        client.worldRenderer.scheduleBlockRender(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
    }

    /** Close the inspected cell with inward-facing opaque geometry. Keep the real vertex field
     * but restore rear faces normally culled against solid neighbours, so nothing beyond the
     * damaged volume becomes visible. No neighbour geometry or material is emitted here. */
    static List<HybridMesh.Face> lining(HybridMesh.Neighbourhood snapshot) {
        var blocks = new ArrayList<>(snapshot.blocks());
        // The six face neighbours of index 13 in the YZX lattice.
        for (int i : new int[] {4, 22, 10, 16, 12, 14}) {
            var b = blocks.get(i);
            if (b.occludes()) blocks.set(i, new HybridMesh.Block(b.mask(), b.organic(), b.anchor(),
                    false, b.bores(), b.logAxis(), b.relief(), b.rigid(), b.fluid()));
        }
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks, snapshot.reliefSites())).faces();
    }
}
