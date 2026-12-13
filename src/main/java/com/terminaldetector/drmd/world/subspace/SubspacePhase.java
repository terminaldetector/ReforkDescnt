package com.terminaldetector.drmd.world.subspace;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** A personal sky phase. Quest code may change it without changing the expedition's mission flags. */
public final class SubspacePhase {
    private SubspacePhase() {}

    public static final int MAX = 100;

    public static boolean valid(int phase) {
        return phase >= 0 && phase <= MAX;
    }

    public static int get(ServerPlayerEntity player) {
        return DescentPlayerData.get(player).subspacePhase();
    }

    /** The next route sync publishes the new value to this pilot inside or near the main gate. */
    public static void set(ServerPlayerEntity player, int phase) {
        if (!player.getServerWorld().getServer().isOnThread())
            throw new IllegalStateException("Subspace phase must be set on the server thread");
        DescentPlayerData.get(player).setSubspacePhase(phase);
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
            dispatcher.register(CommandManager.literal("ugsubspace")
                .then(CommandManager.literal("phase").requires(source -> source.hasPermissionLevel(2))
                    .executes(ctx -> {
                        var source = ctx.getSource();
                        int current = get(source.getPlayerOrThrow());
                        source.sendFeedback(() -> Text.translatable("message.drmd.subspace.phase", current), false);
                        return 1;
                    })
                    .then(CommandManager.argument("value", IntegerArgumentType.integer(0, MAX))
                        .executes(ctx -> {
                            var source = ctx.getSource();
                            int phase = IntegerArgumentType.getInteger(ctx, "value");
                            set(source.getPlayerOrThrow(), phase);
                            source.sendFeedback(() -> Text.translatable("message.drmd.subspace.phase", phase), false);
                            return 1;
                        })))));
    }
}
