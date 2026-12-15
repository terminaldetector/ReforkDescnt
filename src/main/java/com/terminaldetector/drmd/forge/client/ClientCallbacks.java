package com.terminaldetector.drmd.forge.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Registration finishes during loading. Each game or render event preserves registration order. */
public final class ClientCallbacks<T> {
    private final List<Consumer<T>> listeners = new ArrayList<>();

    public void register(Consumer<T> listener) {
        listeners.add(listener);
    }

    /** A world background must precede the first-person overlays on the same render stage. */
    public void registerFirst(Consumer<T> listener) {
        listeners.addFirst(listener);
    }

    public void fire(T value) {
        for (int i = 0; i < listeners.size(); i++) listeners.get(i).accept(value);
    }
}
