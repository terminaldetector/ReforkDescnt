package com.terminaldetector.drmd.cubic;

import dev.fallingcloud.bettercubicchunks.BetterCubicChunks;
import dev.fallingcloud.bettercubicchunks.client.compat.ClientCompat;
import dev.fallingcloud.bettercubicchunks.config.BccConfig;
import dev.fallingcloud.bettercubicchunks.core.ActivePacking;
import dev.fallingcloud.bettercubicchunks.server.command.BccCommands;
import dev.fallingcloud.bettercubicchunks.worldgen.CubicWorldgen;
import dev.fallingcloud.bettercubicchunks.worldgen.GeneratorBands;
import dev.fallingcloud.bettercubicchunks.worldgen.LayeredBiomeSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import dev.fallingcloud.bettercubicchunks.client.ClientCubes;
import dev.fallingcloud.bettercubicchunks.core.CubicDimensions;
import net.minecraft.core.registries.Registries;
import dev.fallingcloud.bettercubicchunks.core.CubePos;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.RegisterEvent;

/** Forge lifecycle for the separately installed Better Cubic Chunks core. */
@Mod("bettercubicchunks")
public final class UngravityCubic {
    public UngravityCubic(FMLJavaModLoadingContext context) {
        BetterCubicChunks.init();
        // Packing is fixed before mod construction. Never switch a running instance on reload.
        if (ActivePacking.PACKING != BccConfig.get().positionPacking()) {
            throw new IllegalStateException("Better Cubic Chunks packing changed during startup. Restart the game.");
        }
        context.getModEventBus().addListener((RegisterEvent event) -> event.register(
                Registries.BIOME_SOURCE, CubicWorldgen.LAYERED_BIOME_SOURCE, () -> LayeredBiomeSource.CODEC));
        var game = MinecraftForge.EVENT_BUS;
        game.addListener((RegisterCommandsEvent event) -> BccCommands.register(event.getDispatcher()));
        game.addListener((AddReloadListenerEvent event) ->
                event.addListener((ResourceManagerReloadListener) GeneratorBands::load));
        ForgeCubicNetwork.install();
        if (FMLEnvironment.dist == Dist.CLIENT) Client.install();
    }

    private static final class Client {
        private static ClientLevel previous;
        private static int lastY;
        private static boolean pending;

        static void install() {
            MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent.Post event) -> {
                var level = Minecraft.getInstance().level;
                // The provider owns the cubic check, including transitions back to ordinary worlds.
                if (level != null) ClientCompat.onClientTick(level);
                refreshAfterJump(level);
                retryMissingCube(level);
            });
        }

        private static long missingKey;
        private static int missingTicks;

        // BCC suppresses LocalPlayer.tick when one of these three points is unavailable.
        // Check from the game tick instead, so missing data cannot stop its own recovery.
        private static void retryMissingCube(ClientLevel level) {
            var client = Minecraft.getInstance();
            var player = client.player;
            if (level == null || player == null || player.level() != level || !CubicDimensions.isCubic(level)
                    || client.isPaused() || player.isSpectator() || client.getConnection() == null) {
                missingTicks = 0;
                return;
            }
            var pos = player.blockPosition();
            if (ClientCubes.isCubeLoaded(level, pos)) {
                if ((pos.getY() & 15) == 0 && !ClientCubes.isCubeLoaded(level, pos.below())) {
                    pos = pos.below();
                } else {
                    int eye = (int) Math.floor(player.getEyeY());
                    if ((eye >> 4) == (pos.getY() >> 4) || ClientCubes.isCubeLoaded(level, pos.atY(eye))) {
                        missingTicks = 0;
                        return;
                    }
                    pos = pos.atY(eye);
                }
            }
            long key = CubePos.ofBlock(pos.getX(), pos.getY(), pos.getZ());
            if (missingKey != key) {
                missingKey = key;
                missingTicks = 0;
            }
            if (++missingTicks < 20) return;
            missingTicks = -20;
            var connection = client.getConnection().getConnection();
            if (ForgeCubicNetwork.supports(connection, MissingPlayerCube.ID)) {
                ForgeCubicNetwork.send(new MissingPlayerCube(key), connection);
                BetterCubicChunks.LOGGER.debug("Requested missing pilot cube {}", CubePos.toString(key));
            }
        }

        // The old and new section windows can be entirely disjoint after a long teleport.
        // Wait for the local cube before re-centring the visibility graph once. Normal flight
        // does not trigger renderer reloads.
        private static void refreshAfterJump(ClientLevel level) {
            var client = Minecraft.getInstance();
            var player = client.player;
            if (level == null || player == null || player.level() != level) {
                previous = null;
                pending = false;
                return;
            }
            int y = player.getBlockY();
            if (previous != level) {
                previous = level;
                pending = false;
            } else if (Math.abs((long) y - lastY) >= 256 && CubicDimensions.isCubic(level)) {
                pending = true;
            }
            lastY = y;
            if (pending && ClientCubes.isCubeLoaded(level, player.blockPosition())) {
                pending = false;
                client.levelRenderer.allChanged();
                BetterCubicChunks.LOGGER.info("Rebuilt cubic view after vertical jump to Y={}", y);
            }
        }
    }
}
