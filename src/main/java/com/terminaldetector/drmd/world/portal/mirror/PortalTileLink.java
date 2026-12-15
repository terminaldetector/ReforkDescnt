package com.terminaldetector.drmd.world.portal.mirror;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.build.PlacementTransaction;
import com.terminaldetector.drmd.world.portal.mirror.StaticPortalActivation.End;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import com.terminaldetector.drmd.world.portal.mirror.PortalNetwork.Node;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.WeakHashMap;

import static com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.*;

/** Scan the two loaded surfaces on clicks only. Unloaded edges are unknown, never treated as air. */
final class PortalTileLink {
    private static final int MAX_TILES = PlacementTransaction.MAX_CELLS / 2;
    private static final Map<ServerPlayerEntity, Selection> SELECTIONS = new WeakHashMap<>();
    private record Selection(RegistryKey<World> dimension, BlockPos start, BlockState state,
                             Map<BlockPos, Node> members) {}

    private PortalTileLink() {}
    static void cancel(ServerPlayerEntity player) { SELECTIONS.remove(player); }

    static void use(ServerWorld world, ServerPlayerEntity player, BlockPos pos, BlockState state, BlockHitResult hit) {
        if (!world.getServer().isOnThread() || player.getServerWorld() != world) return;
        var first = SELECTIONS.remove(player);
        if (player.isSneaking()) {
            StaticPortalActivation.use(world, player, pos, hit);
            return;
        }
        try {
            var result = select(world, player, pos.toImmutable(), state, hit, first);
            if (result == null) {
                // A single tile participates in the same saved long-distance routes as a panel.
                StaticPortalActivation.use(world, player, pos, hit);
                return;
            }
            StaticPortalActivation.cancel(player);
            player.sendMessage(result, true);
        } catch (RuntimeException failure) {
            DescentMod.LOGGER.error("Portal tile link at {} failed", pos, failure);
            player.sendMessage(manual("failed"), true);
        }
    }

    private static Text manual(String key) { return Text.translatable("message.drmd.portal.manual." + key); }
    private static Text message(String key, Object... args) { return Text.translatable("message.drmd.portal.tile." + key, args); }

    private static Text select(ServerWorld world, ServerPlayerEntity player, BlockPos pos, BlockState state,
                               BlockHitResult hit, Selection first) {
        if (!StaticPortalActivation.hitAllowed(world, player, pos, hit)) return manual("denied");
        if (state.get(LINKED)) return manual("busy");
        var target = new HashMap<BlockPos, PortalPanelBlockEntity>();
        var error = scan(world, player, pos, state, target);
        if (error != null) return error;
        if (first == null && target.size() == 1) return null;
        if (first == null) {
            var snapshot = new HashMap<BlockPos, Node>();
            target.forEach((p, panel) -> snapshot.put(p, Node.capture(panel, state)));
            SELECTIONS.put(player, new Selection(world.getRegistryKey(), pos, state, snapshot));
            return message("selected", snapshot.size());
        }
        if (!first.dimension.equals(world.getRegistryKey())) return message("changed");
        if (first.members.containsKey(pos)) return manual("overlap");

        // Remember immutable addresses, never references to a world or loaded chunk.
        // If the player has travelled, the source can be completely outside simulation.
        var access = WorldAccess.of(world);
        if (first.members.keySet().stream().anyMatch(p -> access.readIfLoaded(p).isEmpty())) {
            var pairs = PortalTileShape.match(first.members.keySet(), first.state.get(FACING),
                    target.keySet(), state.get(FACING));
            if (pairs.isEmpty()) return message("mismatch", first.members.size(), target.size());
            var routes = new HashMap<Node,Node>();
            pairs.forEach((a,b) -> routes.put(first.members.get(a), Node.capture(target.get(b), state)));
            return PortalNetwork.get(world).reserveTiles(player, routes)
                    ? message("activated", pairs.size()) : message("changed");
        }
        var source = new HashMap<BlockPos, PortalPanelBlockEntity>();
        error = scan(world, player, first.start, first.state, source);
        if (error != null) return error;
        if (!first.members.keySet().equals(source.keySet())) return message("changed");
        for (var cell : source.entrySet())
            if (!first.members.get(cell.getKey()).matches(first.state,cell.getValue())) return message("changed");

        var pairs = PortalTileShape.match(source.keySet(), first.state.get(FACING), target.keySet(), state.get(FACING));
        if (pairs.isEmpty()) return message("mismatch", source.size(), target.size());
        var changes = new ArrayList<PlacementTransaction.Change<End, Boolean>>();
        pairs.forEach((a, b) -> {
            changes.add(new End(a, first.state, source.get(a), b).change());
            changes.add(new End(b, state, target.get(b), a).change());
        });
        var result = PlacementTransaction.commit(changes, new PlacementTransaction.Storage<End, Boolean>() {
            public Boolean read(End endpoint) { return endpoint.read(world); }
            public boolean write(End endpoint, Boolean linked) { return endpoint.write(world, linked); }
        }, () -> player.getServerWorld() == world && changes.stream()
                .allMatch(change -> StaticPortalActivation.allowed(player, new Box(change.position().pos()))));
        if (!result.committed()) {
            if (result.status() == PlacementTransaction.Status.ROLLBACK_FAILED || result.failure() != null)
                DescentMod.LOGGER.error("Portal tile transaction failed at {} ({})", pos, result.status(), result.failure());
            return manual("failed");
        }
        // Publish only after the complete reciprocal mapping has survived reentrant callbacks.
        for (var change : changes) {
            var end = change.position();
            try {
                world.updateListeners(end.pos(), end.before(), end.after(), Block.NOTIFY_LISTENERS);
                world.getChunkManager().markForUpdate(end.pos());
            } catch (RuntimeException failure) {
                DescentMod.LOGGER.error("Committed portal tile notification failed at {}", end.pos(), failure);
            }
        }
        return message("activated", pairs.size());
    }

    private static Text scan(ServerWorld world, ServerPlayerEntity player, BlockPos start, BlockState state,
                             Map<BlockPos, PortalPanelBlockEntity> result) {
        var access = WorldAccess.of(world);
        var pending = new ArrayDeque<BlockPos>();
        var seen = new HashSet<BlockPos>();
        pending.add(start);
        var axis = state.get(FACING).getAxis();
        while (!pending.isEmpty()) {
            var p = pending.removeFirst();
            if (!seen.add(p) || world.isOutOfHeightLimit(p)) continue;
            var current = access.readIfLoaded(p).orElse(null);
            if (current == null) return message("unloaded");
            // Different normals and already active tiles form independent sections of the room.
            if (current != state) continue;
            if (result.size() == MAX_TILES) return message("large", MAX_TILES);
            if (!StaticPortalActivation.allowed(player, new Box(p))) return manual("denied");
            if (!(world.getBlockEntity(p) instanceof PortalPanelBlockEntity panel)
                    || !panel.ordinaryPanel() || panel.networkLinked() || panel.isLinked()
                    || panel.getLinkPartnerPos() != null || panel.getLinkPartnerDim() != null) return manual("busy");
            result.put(p, panel);
            for (Direction side : Direction.values()) if (side.getAxis() != axis) pending.addLast(p.offset(side));
        }
        return result.isEmpty() ? message("changed") : null;
    }
}
