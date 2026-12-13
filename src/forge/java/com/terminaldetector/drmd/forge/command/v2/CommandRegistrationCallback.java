package com.terminaldetector.drmd.forge.command.v2;

import com.mojang.brigadier.CommandDispatcher;
import com.terminaldetector.drmd.forge.event.Hook;
import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;

@FunctionalInterface
public interface CommandRegistrationCallback {
    Hook<CommandRegistrationCallback> EVENT = new Hook<>();

    void register(CommandDispatcher<ServerCommandSource> dispatcher, CommandRegistryAccess access,
                  CommandManager.RegistrationEnvironment environment);
}
