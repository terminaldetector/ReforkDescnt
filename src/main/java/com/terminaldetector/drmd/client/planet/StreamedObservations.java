package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.MemorySectionStorage;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Packet order, not camera reads, determines when a measured tile leaves the horizon. */
final class StreamedObservations {
    private final MemorySectionStorage.PacketWindow packets = new MemorySectionStorage.PacketWindow();
    private final ConcurrentHashMap<Long,SurfaceSection> decoded = new ConcurrentHashMap<>();

    SurfaceSection peek(long key) { return decoded.get(key); }

    /** Called under the packet lock. Copy only references to immutable decoded tiles. */
    Long2ObjectOpenHashMap<SurfaceSection> snapshot() {
        return new Long2ObjectOpenHashMap<>(decoded);
    }

    long put(long key, SurfaceSection tile, MeshSurfaceReader reader) {
        Long expired = packets.received(key);
        decoded.put(key,tile);
        if (expired == null) return Long.MIN_VALUE;
        if (reader != null) reader.preserve(expired,decoded.get(expired));
        decoded.remove(expired);
        return expired;
    }

    private SurfaceSection at(int x,int z,int level) {
        return peek(SectionKey.of(level,SectionKey.sectionOf(x,level),SectionKey.sectionOf(z,level)));
    }

    short heightAt(int x,int z,int level) {
        var s=at(x,z,level);
        return s==null ? SurfaceSection.NO_HEIGHT : s.height(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level));
    }

    float surfaceY(int x,int z,int level) {
        var s=at(x,z,level);
        return s==null ? SurfaceSection.NO_HEIGHT : s.surfaceY(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level));
    }

    float reliefY(int x,int z,int level) {
        var s=at(x,z,level);
        return s==null ? SurfaceSection.NO_HEIGHT : s.reliefY(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level));
    }

    long relief(int x,int z,int level) {
        var s=at(x,z,level);
        return s==null ? 0 : s.relief(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level));
    }

    int colourAt(int x,int z,int level) {
        var s=at(x,z,level);
        return s==null ? 0 : s.colour(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level));
    }
}
