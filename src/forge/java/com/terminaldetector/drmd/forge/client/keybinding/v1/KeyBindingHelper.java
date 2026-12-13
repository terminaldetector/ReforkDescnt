package com.terminaldetector.drmd.forge.client.keybinding.v1;

import com.terminaldetector.drmd.forge.client.ForgeClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;

public final class KeyBindingHelper {
    private KeyBindingHelper() {}

    public static KeyBinding registerKeyBinding(KeyBinding key) {
        ForgeClient.onModEvent(RegisterKeyMappingsEvent.class, event -> event.register(key));
        return key;
    }

    public static InputUtil.Key getBoundKeyOf(KeyBinding key) {
        return key.getKey();
    }
}
