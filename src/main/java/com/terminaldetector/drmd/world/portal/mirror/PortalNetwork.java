package com.terminaldetector.drmd.world.portal.mirror;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.PersistentState;

import java.util.*;

import static com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.*;

/**
 * One desired reciprocal link per address, scoped to this dimension's data storage.
 * The block entities are projections of the saved routes. A cold endpoint can wait
 * until normal loading or PortalExitInterest makes its actual cube available.
 */
final class PortalNetwork extends PersistentState {
    private static final int MAX_PAIRS = 16384;
    private static final Type<PortalNetwork> TYPE = new Type<>(PortalNetwork::new, PortalNetwork::read, null);
    private final Map<BlockPos, Pair> endpoints = new HashMap<>();
    private final Map<UUID, Pair> routers = new HashMap<>();

    static PortalNetwork get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "drmd_portal_network");
    }

    record Node(BlockPos pos, UUID address, Direction facing, boolean tile) {
        static Node capture(PortalPanelBlockEntity panel, BlockState state) {
            return new Node(panel.getPos().toImmutable(), panel.ensureAddress(), state.get(FACING),
                    state.isOf(ModWorldBlocks.PORTAL_TILE));
        }

        Box bounds() { return tile ? new Box(pos) : panelBox(pos, facing); }

        boolean compatible(Node other) {
            return tile == other.tile && !address.equals(other.address) && !bounds().intersects(other.bounds());
        }

        boolean matches(BlockState state, PortalPanelBlockEntity panel) {
            return state.isOf(tile ? ModWorldBlocks.PORTAL_TILE : ModWorldBlocks.PORTAL_PANEL)
                    && state.get(CHANNEL) == 0 && state.get(FACING) == facing
                    && panel.ordinaryPanel() && address.equals(panel.address()) && pos.equals(panel.getPos());
        }

        NbtCompound save() {
            var tag = new NbtCompound();
            tag.putIntArray("position", new int[]{pos.getX(), pos.getY(), pos.getZ()});
            tag.putUuid("address", address);
            tag.putInt("face", facing.getId());
            tag.putBoolean("tile", tile);
            return tag;
        }

        static Node read(NbtCompound tag) {
            var at = tag.getIntArray("position");
            int face = tag.getInt("face");
            if (at.length != 3 || !tag.containsUuid("address") || !tag.contains("face", NbtElement.INT_TYPE)
                    || face < 0 || face >= 6 || Math.abs((long)at[0]) >= 30000000 || Math.abs((long)at[2]) >= 30000000
                    || Math.abs((long)at[1]) >= 30000000) return null;
            return new Node(new BlockPos(at[0], at[1], at[2]), tag.getUuid("address"), Direction.byId(face), tag.getBoolean("tile"));
        }
    }

    private record Pair(Node a, Node b, UUID router) {
        Node at(BlockPos pos) { return pos.equals(a.pos) ? a : b; }
        Node other(BlockPos pos) { return pos.equals(a.pos) ? b : a; }
    }

    private void put(Pair pair) {
        if (pair == null) return;
        endpoints.put(pair.a.pos, pair);
        endpoints.put(pair.b.pos, pair);
        if (pair.router != null) routers.put(pair.router, pair);
    }

    private void remove(Pair pair) {
        if (pair == null) return;
        endpoints.remove(pair.a.pos, pair);
        endpoints.remove(pair.b.pos, pair);
        if (pair.router != null) routers.remove(pair.router, pair);
    }

    /** Users can change a route only through its own controller. Manual activation
     * has no controller and can only claim unassigned endpoints. */
    boolean switchPair(ServerPlayerEntity player, UUID router, Node a, Node b) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread()) return false;
        Pair old = router == null ? null : routers.get(router);
        if (a == null && b == null && old == null) return true;
        Pair next = null;
        if (a != null || b != null) {
            if (a == null || b == null || !a.compatible(b) || old == null && endpoints.size() >= MAX_PAIRS * 2)
                return false;
            for (var node : List.of(a, b)) {
                var active = endpoints.get(node.pos);
                if (active != null && (active != old || !node.equals(active.at(node.pos)))) return false;
                var state = WorldAccess.of(world).readIfLoaded(node.pos).orElse(null);
                if (state != null && (!(state.getBlock() instanceof PortalPanelBlock)
                        || !(world.getBlockEntity(node.pos) instanceof PortalPanelBlockEntity panel)
                        || !node.matches(state, panel))) return false;
            }
            next = new Pair(a, b, router);
        }
        var affected = new LinkedHashSet<Node>();
        if (old != null) { affected.add(old.a); affected.add(old.b); }
        if (next != null) { affected.add(a); affected.add(b); }
        if (!permitted(player, affected)) return false;

        // The server thread stages all currently resident endpoints before publication.
        // Swapping the table back also restores the desired state of every cold endpoint.
        remove(old);
        put(next);
        boolean committed = false;
        try {
            for (var node : affected) if (!sync(world, node, false)) return false;
            if (player.getServerWorld() != world || !permitted(player, affected)) return false;
            committed = true;
            markDirty();
        } catch (RuntimeException failure) {
            DescentMod.LOGGER.error("Portal route change failed", failure);
            return false;
        } finally {
            if (!committed) {
                remove(next);
                put(old);
                for (var node : affected) restore(world, node);
            }
        }
        for (var node : affected) publish(world, node.pos);
        return true;
    }

    /** Atomically publish all cold tile reservations. If a block is replaced while
     * unloaded its UUID will not match and reconcile will revoke just that pair. */
    boolean reserveTiles(ServerPlayerEntity player, Map<Node,Node> routes) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread() || routes.isEmpty()
                || endpoints.size() / 2 + routes.size() > MAX_PAIRS) return false;
        var plan = new ArrayList<Pair>(routes.size());
        var nodes = new LinkedHashSet<Node>();
        var positions = new HashSet<BlockPos>();
        for (var entry : routes.entrySet()) {
            var a = entry.getKey();
            var b = entry.getValue();
            if (!a.tile || !b.tile || !a.compatible(b) || endpoints.containsKey(a.pos)
                    || endpoints.containsKey(b.pos) || !positions.add(a.pos) || !positions.add(b.pos)) return false;
            nodes.add(a);
            nodes.add(b);
            plan.add(new Pair(a,b,null));
        }
        if (!permitted(player, nodes)) return false;
        boolean committed = false;
        plan.forEach(this::put);
        try {
            for (var node : nodes) if (!sync(world,node,false)) return false;
            if (player.getServerWorld() != world || !permitted(player,nodes)) return false;
            for (var pair : plan)
                if (endpoints.get(pair.a.pos) != pair || endpoints.get(pair.b.pos) != pair) return false;
            markDirty();
            committed = true;
        } finally {
            if (!committed) {
                plan.forEach(this::remove);
                for (var node : nodes) restore(world,node);
            }
        }
        for (var node : nodes) publish(world,node.pos);
        return true;
    }

    private static boolean permitted(ServerPlayerEntity player, Set<Node> nodes) {
        for (var node : nodes)
            if (!StaticPortalActivation.allowed(player, node.bounds(), false)) return false;
        return true;
    }

    /** A missing/changed endpoint invalidates a route, but never grants authority over its replacement. */
    private boolean sync(ServerWorld world, Node node, boolean notify) {
        var current = WorldAccess.of(world).readIfLoaded(node.pos).orElse(null);
        if (current == null) return true;
        Pair pair = endpoints.get(node.pos);
        if (!(current.getBlock() instanceof PortalPanelBlock)
                || !(world.getBlockEntity(node.pos) instanceof PortalPanelBlockEntity panel)
                || !node.matches(current, panel)) return pair == null;
        if (pair != null && !pair.at(node.pos).equals(node)) return false;
        return apply(world, current, panel, pair == null ? null : pair.other(node.pos).pos, notify);
    }

    private static boolean apply(ServerWorld world, BlockState state, PortalPanelBlockEntity panel,
                                 BlockPos target, boolean notify) {
        var pos = panel.getPos();
        boolean active = target != null;
        if (!panel.networkLinked()) {
            if (!active) return true;
            if (state.get(LINKED) || panel.isLinked() || panel.getLinkPartnerPos() != null
                    || panel.getLinkPartnerDim() != null) return false;
        } else if (active && state.get(LINKED) && panel.isLinked() && target.equals(panel.getLinkPartnerPos())
                && world.getRegistryKey().equals(panel.getLinkPartnerDim())) return true;

        // Check the quiet flag write before revoking a working link. If a callback
        // fails after storing the flag, restore only this original block entity.
        var desired = state.with(LINKED, active);
        var previous = panel.getLinkPartnerPos();
        boolean managed = panel.networkLinked();
        boolean updated = false;
        try {
            if (state != desired && !world.setBlockState(pos, desired, Block.FORCE_STATE)) return false;
            if (WorldAccess.of(world).readIfLoaded(pos).orElse(null) != desired || world.getBlockEntity(pos) != panel
                    || !panel.ordinaryPanel() || panel.networkLinked() != managed
                    || !Objects.equals(previous, panel.getLinkPartnerPos())) return false;
            // Release old warmup and crossings even when rerouting a still-lit face.
            panel.route(target, world);
            updated = panel.networkLinked() == active && panel.isLinked() == active
                    && Objects.equals(target, panel.getLinkPartnerPos());
            if (!updated) return false;
        } finally {
            if (!updated && state != desired && WorldAccess.of(world).readIfLoaded(pos).orElse(null) == desired
                    && world.getBlockEntity(pos) == panel && panel.ordinaryPanel() && panel.networkLinked() == managed
                    && Objects.equals(previous, panel.getLinkPartnerPos()) && !world.setBlockState(pos, state, Block.FORCE_STATE))
                DescentMod.LOGGER.error("Could not restore the original portal flag at {}", pos);
        }
        if (notify) publish(world, pos);
        return true;
    }

    private static void publish(ServerWorld world, BlockPos pos) {
        try {
            var current = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
            if (current == null || !(current.getBlock() instanceof PortalPanelBlock)) return;
            world.updateListeners(pos, current, current, Block.NOTIFY_LISTENERS);
            world.getChunkManager().markForUpdate(pos);
        } catch (RuntimeException failure) {
            DescentMod.LOGGER.error("Portal synchronization notification failed at {}", pos, failure);
        }
    }

    private void restore(ServerWorld world, Node node) {
        try {
            if (!sync(world, node, true)) DescentMod.LOGGER.warn("Could not reconcile portal at {}", node.pos);
        } catch (RuntimeException failure) {
            DescentMod.LOGGER.error("Portal reconciliation failed at {}", node.pos, failure);
        }
    }

    void disconnect(ServerWorld world, UUID router) {
        Pair pair = routers.get(router);
        if (pair != null) invalidate(world, pair, null);
    }

    private void invalidate(ServerWorld world, Pair pair, BlockPos removed) {
        remove(pair);
        markDirty();
        if (!pair.a.pos.equals(removed)) restore(world, pair.a);
        if (!pair.b.pos.equals(removed)) restore(world, pair.b);
    }

    boolean removed(ServerWorld world, BlockPos pos, PortalPanelBlockEntity panel) {
        var pair = endpoints.get(pos);
        if (pair == null || !pair.at(pos).address.equals(panel.address())) return panel.networkLinked();
        invalidate(world, pair, pos);
        return true;
    }

    boolean reconcile(ServerWorld world, BlockPos pos, BlockState state, PortalPanelBlockEntity panel) {
        var pair = endpoints.get(pos);
        if (pair == null) {
            if (!panel.networkLinked()) return true;
            apply(world, state, panel, null, true);
            return false;
        }
        var other = pair.other(pos);
        // FULL destinations might not be ticking. Project the far half here as well,
        // only after validating its saved address on the actual loaded block entity.
        if (!pair.at(pos).matches(state, panel) || !apply(world, state, panel, other.pos, true)
                || !sync(world, other, true)) {
            invalidate(world, pair, null);
            return false;
        }
        return true;
    }

    static PortalNetwork read(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
        var network = new PortalNetwork();
        var pairs = tag.getList("pairs", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(MAX_PAIRS, pairs.size()); i++) {
            var entry = pairs.getCompound(i);
            Node a = Node.read(entry.getCompound("a")), b = Node.read(entry.getCompound("b"));
            UUID router = entry.containsUuid("router") ? entry.getUuid("router") : null;
            if (a == null || b == null || !a.compatible(b) || network.endpoints.containsKey(a.pos)
                    || network.endpoints.containsKey(b.pos) || router != null && network.routers.containsKey(router)) continue;
            network.put(new Pair(a, b, router));
        }
        return network;
    }

    @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
        var pairs = new NbtList();
        endpoints.forEach((pos, pair) -> {
            if (!pair.a.pos.equals(pos)) return;
            var entry = new NbtCompound();
            entry.put("a", pair.a.save());
            entry.put("b", pair.b.save());
            if (pair.router != null) entry.putUuid("router", pair.router);
            pairs.add(entry);
        });
        tag.put("pairs", pairs);
        return tag;
    }
}
