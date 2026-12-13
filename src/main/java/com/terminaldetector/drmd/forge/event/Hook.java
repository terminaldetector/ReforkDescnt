package com.terminaldetector.drmd.forge.event;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Keeps the shared systems in registration order within one Forge phase. Some
 * systems install listeners lazily, including from inside other callbacks.
 */
public final class Hook<T> {
    private final CopyOnWriteArrayList<T> listeners = new CopyOnWriteArrayList<>();

    public void register(T listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    void fire(Consumer<T> invoke) {
        listeners.forEach(invoke);
    }
}
