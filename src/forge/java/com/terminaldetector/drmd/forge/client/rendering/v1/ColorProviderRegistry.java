package com.terminaldetector.drmd.forge.client.rendering.v1;

import com.terminaldetector.drmd.forge.client.ForgeClient;
import net.minecraft.client.color.item.ItemColorProvider;
import net.minecraft.item.ItemConvertible;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;

public enum ColorProviderRegistry {
    ITEM;

    public void register(ItemColorProvider provider, ItemConvertible... items) {
        ForgeClient.onModEvent(RegisterColorHandlersEvent.Item.class, event -> event.register(provider, items));
    }
}
