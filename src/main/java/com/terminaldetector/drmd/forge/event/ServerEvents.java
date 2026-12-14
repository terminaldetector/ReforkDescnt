package com.terminaldetector.drmd.forge.event;

import com.terminaldetector.drmd.ai.LunarDronePattern;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.forge.entity.event.v1.ServerEntityWorldChangeEvents;
import com.terminaldetector.drmd.forge.entity.event.v1.ServerLivingEntityEvents;
import com.terminaldetector.drmd.forge.entity.event.v1.ServerPlayerEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerChunkEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerLifecycleEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import com.terminaldetector.drmd.world.contraption.SupportLossQueue;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** Server-side callbacks also run in single player. Filter by logical world, never physical distribution. */
public final class ServerEvents {
    private static boolean installed;
    private final Map<ServerWorld, Pending> worlds = new IdentityHashMap<>();
    private final Map<ServerPlayerEntity, ServerPlayerEntity> originals = new IdentityHashMap<>();

    private ServerEvents() {}

    public static synchronized void install() {
        if (installed) return;
        new ServerEvents().bind();
        installed = true;
    }

    private void bind() {
        var bus = MinecraftForge.EVENT_BUS;
        bus.addListener((RegisterCommandsEvent e) -> CommandRegistrationCallback.EVENT.fire(
                f -> f.register(e.getDispatcher(), e.getBuildContext(), e.getCommandSelection())));
        bus.addListener((ServerStartedEvent e) -> ServerLifecycleEvents.SERVER_STARTED.fire(f -> f.accept(e.getServer())));
        bus.addListener((ServerStoppingEvent e) -> ServerLifecycleEvents.SERVER_STOPPING.fire(f -> f.accept(e.getServer())));
        bus.addListener((ServerStoppedEvent e) -> {
            originals.clear();
            worlds.clear();
            ServerLifecycleEvents.SERVER_STOPPED.fire(f -> f.accept(e.getServer()));
        });
        bus.addListener((TickEvent.ServerTickEvent.Pre e) -> ServerTickEvents.START_SERVER_TICK.fire(f -> f.accept(e.getServer())));
        bus.addListener((TickEvent.ServerTickEvent.Post e) -> ServerTickEvents.END_SERVER_TICK.fire(f -> f.accept(e.getServer())));
        bus.addListener((TickEvent.LevelTickEvent.Pre e) -> {
            if (e.level instanceof ServerWorld world) {
                pending(world).drain(world);
                ServerTickEvents.START_WORLD_TICK.fire(f -> f.accept(world));
            }
        });
        bus.addListener((TickEvent.LevelTickEvent.Post e) -> {
            if (e.level instanceof ServerWorld world) {
                pending(world).drain(world);
                ServerTickEvents.END_WORLD_TICK.fire(f -> f.accept(world));
                SupportLossQueue.tick(world);
                com.terminaldetector.drmd.world.engineer.DrillRecovery.tick(world);
            }
        });
        bus.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerWorld world) {
                worlds.remove(world);
                ServerWorldEvents.UNLOAD.fire(f -> f.accept(world.getServer(), world));
            }
        });

        bus.addListener((ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof ServerWorld world && e.getChunk() instanceof WorldChunk chunk)
                pending(world).chunks.put(chunk.getPos(), chunk);
        });
        bus.addListener((ChunkEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerWorld world) {
                Pending p = worlds.get(world);
                if (p != null) p.chunks.remove(e.getChunk().getPos(), e.getChunk());
            }
        });
        bus.addListener(EventPriority.LOWEST, (EntityJoinLevelEvent e) -> {
            if (e.getLevel() instanceof ServerWorld world) {
                pending(world).joins.put(e.getEntity(), e);
                // Register only the tagged UUID, without looking up chunks during
                // promotion. Another patrol may request a slot before the next drain.
                if (!e.isCanceled() && e.getEntity() instanceof ProjectileEntity shot && world.getServer().isOnThread())
                    LunarDronePattern.onLoad(world,shot);
            }
        });
        bus.addListener((EntityLeaveLevelEvent e) -> {
            if (e.getLevel() instanceof ServerWorld world) {
                Pending p = worlds.get(world);
                if (p == null || p.joins.remove(e.getEntity()) == null)
                    ServerEntityEvents.ENTITY_UNLOAD.fire(f -> f.accept(e.getEntity(), world));
                else if (e.getEntity() instanceof ProjectileEntity shot)
                    LunarDronePattern.onUnload(world,shot);
            }
        });
        bus.addListener(EventPriority.LOWEST, (LivingDeathEvent e) -> {
            if (e.getEntity().getWorld() instanceof ServerWorld world)
                pending(world).deaths.put(e.getEntity(), e);
        });
        bus.addListener(EventPriority.LOWEST, (BlockEvent.BreakEvent e) -> {
            if (!(e instanceof PlayerBlockBreakEvents.PermissionProbe) && e.getLevel() instanceof ServerWorld world) {
                BlockEntity entity = e.getState().hasBlockEntity() ? world.getBlockEntity(e.getPos()) : null;
                pending(world).breaks.addLast(new Break(e, entity));
            }
        });

        // Clone runs before the new connection is ready. Sync flight and equipment on respawn only.
        bus.addListener((PlayerEvent.Clone e) -> {
            if (e.getOriginal() instanceof ServerPlayerEntity old && e.getEntity() instanceof ServerPlayerEntity player) {
                finishDeath(old);
                originals.put(player, old);
            }
        });
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity player) {
                ServerPlayerEntity old = originals.remove(player);
                if (old != null) ServerPlayerEvents.AFTER_RESPAWN.fire(f -> f.respawn(old, player, e.isEndConquered()));
            }
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity player) {
                finishDeath(player);
                originals.remove(player);
            }
        });
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity player) {
                var server = player.getServerWorld().getServer();
                var from = server.getWorld(e.getFrom());
                var to = server.getWorld(e.getTo());
                if (from != null && to != null)
                    ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.fire(f -> f.change(player, from, to));
            }
        });
    }

    private Pending pending(ServerWorld world) {
        return worlds.computeIfAbsent(world, key -> new Pending());
    }

    // A same-tick respawn or reconnect can reuse the UUID before the next level tick.
    // Release old flight and boarding state before the new player starts using it.
    private void finishDeath(ServerPlayerEntity player) {
        var p = worlds.get(player.getServerWorld());
        if (p != null) notifyDeath(p.deaths.remove(player));
    }

    private static void notifyDeath(LivingDeathEvent event) {
        if (event != null && !event.isCanceled())
            ServerLivingEntityEvents.AFTER_DEATH.fire(f -> f.accept(event.getEntity(), event.getSource()));
    }

    private record Break(BlockEvent.BreakEvent event, BlockEntity entity) {}

    /**
     * Forge can post joins before chunk promotion finishes. World reads inside those
     * events can deadlock the server. Drain only from level ticks, with no tickets or
     * synchronous loads. Limit work per phase even when generation triggers more loads.
     */
    private static final class Pending {
        private final LinkedHashMap<ChunkPos, WorldChunk> chunks = new LinkedHashMap<>();
        private final Map<Entity, EntityJoinLevelEvent> joins = new IdentityHashMap<>();
        private final LinkedHashMap<LivingEntity, LivingDeathEvent> deaths = new LinkedHashMap<>();
        private final ArrayDeque<Break> breaks = new ArrayDeque<>();

        void drain(ServerWorld world) {
            for (int n = Math.min(32, chunks.size()); n > 0 && !chunks.isEmpty(); n--) {
                var entry = chunks.pollFirstEntry();
                var pos = entry.getKey();
                if (world.getChunkManager().getWorldChunk(pos.x, pos.z) == entry.getValue())
                    ServerChunkEvents.CHUNK_LOAD.fire(f -> f.accept(world, entry.getValue()));
            }
            if (!joins.isEmpty()) {
                var snapshot = joins.values().toArray(EntityJoinLevelEvent[]::new);
                for (var event : snapshot) {
                    Entity entity = event.getEntity();
                    if (!joins.remove(entity,event)) continue;
                    if (!event.isCanceled() && !entity.isRemoved() && world.getEntity(entity.getUuid()) == entity)
                        ServerEntityEvents.ENTITY_LOAD.fire(f -> f.accept(entity, world));
                    else if (entity instanceof ProjectileEntity && world.getEntity(entity.getUuid())==null)
                        LunarDronePattern.onUnload(world,entity);
                }
            }
            for (int n = deaths.size(); n > 0 && !deaths.isEmpty(); n--)
                notifyDeath(deaths.pollFirstEntry().getValue());
            for (int n = breaks.size(); n > 0; n--) {
                var action = breaks.removeFirst();
                var event = action.event();
                var pos = event.getPos();
                if (event.isCanceled() || event.getPlayer().getWorld() != world) continue;
                var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null && !chunk.getBlockState(pos).isOf(event.getState().getBlock()))
                    PlayerBlockBreakEvents.AFTER.fire(f -> f.afterBlockBreak(
                            world, event.getPlayer(), pos, event.getState(), action.entity()));
            }
        }
    }
}
