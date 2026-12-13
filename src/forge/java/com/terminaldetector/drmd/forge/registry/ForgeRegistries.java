package com.terminaldetector.drmd.forge.registry;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.item.ItemGroup;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.Identifier;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegisterEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Shared definitions keep direct links (egg → type, BlockItem → block). Construct the graph
 * once, after Forge unfreezes intrusive holders, then publish each value in its own event.
 * No direct writes to vanilla registries, including codec and creative-tab registries.
 */
public final class ForgeRegistries {
    private ForgeRegistries() {}

    private static final Map<RegistryKey<?>, Map<Identifier, Consumer<RegisterEvent>>> pending = new LinkedHashMap<>();
    private static final Map<EntityType<? extends LivingEntity>, Supplier<DefaultAttributeContainer.Builder>> attributes = new LinkedHashMap<>();
    private static final Map<RegistryKey<ItemGroup>, Consumer<ItemGroup.Entries>> contents = new LinkedHashMap<>();
    private static boolean collecting;

    public static void install(IEventBus modBus, Runnable initialize) {
        modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, new Consumer<>() {
            private boolean initialized;

            @Override
            public void accept(RegisterEvent event) {
                if (!initialized) {
                    initialized = true;
                    collecting = true;
                    try {
                        initialize.run();
                    } finally {
                        collecting = false;
                    }
                }
                var group = pending.remove(event.getRegistryKey());
                if (group != null) group.values().forEach(callback -> callback.accept(event));
            }
        });
        modBus.addListener(ForgeRegistries::createAttributes);
        modBus.addListener(ForgeRegistries::buildTab);
    }

    public static <V, T extends V> T register(Registry<V> registry, RegistryKey<V> key, T value) {
        return register(registry, key.getValue(), value);
    }

    public static <V, T extends V> T register(Registry<V> registry, Identifier name, T value) {
        if (!collecting) throw new IllegalStateException("Out-of-phase registration of " + name);
        var key = registry.getKey();
        var group = pending.computeIfAbsent(key, ignored -> new LinkedHashMap<>());
        if (group.putIfAbsent(name, event -> event.register(key, name, () -> value)) != null) {
            throw new IllegalStateException("Duplicate " + name + " in " + key);
        }
        return value;
    }

    public static <T extends Entity> EntityType<T> entity(Registry<EntityType<?>> registry, Identifier name,
                                                           EntityType.Builder<T> builder) {
        return register(registry, name, builder.build(name.toString()));
    }

    // Even constructing a vanilla builder reads forge:swim_speed. Wait until attributes are bound.
    public static void attributes(EntityType<? extends LivingEntity> type, Supplier<DefaultAttributeContainer.Builder> builder) {
        if (attributes.putIfAbsent(type, builder) != null) {
            throw new IllegalStateException("Duplicate attributes for " + type);
        }
    }

    private static void createAttributes(EntityAttributeCreationEvent event) {
        if (!pending.isEmpty()) throw new IllegalStateException("Missing Forge registry events for " + pending.keySet());
        attributes.forEach((type, builder) -> event.put(type, builder.get().build()));
        attributes.clear();
    }

    public static void contents(RegistryKey<ItemGroup> tab, Consumer<ItemGroup.Entries> insert) {
        contents.merge(tab, insert, Consumer::andThen);
    }

    private static void buildTab(BuildCreativeModeTabContentsEvent event) {
        var insert = contents.get(event.getTabKey());
        if (insert != null) insert.accept(event);
    }
}
