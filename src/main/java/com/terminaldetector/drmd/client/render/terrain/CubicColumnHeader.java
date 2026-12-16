package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicSendWindow;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import io.netty.buffer.ByteBuf;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

/** Optimizations for BCC's synthetic column before its individual cube packets arrive. */
public final class CubicColumnHeader {
    private static final String EMPTY = "dev.fallingcloud.bettercubicchunks.chunk.EmptyCubeSection";
    private static final boolean TRACE = Boolean.getBoolean("drmd.cubicColumnStats");
    private static final AtomicBoolean HEADER = new AtomicBoolean(), SNAPSHOT = new AtomicBoolean();
    private record Template(int count, WeakReference<byte[]> bytes) {}
    private static volatile Template template;

    private CubicColumnHeader() {}

    /** The provider, never the network, identifies the cached all-empty encoding. */
    public static void remember(byte[] bytes, int count) {
        if (count < 128 || bytes == null || bytes.length == 0 || bytes.length % count != 0) return;
        Template current = template;
        if (current != null && current.count == count && current.bytes.get() == bytes) return;
        var bcc = PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
        if (bcc != null && CubicSendWindow.BCC_VERSION.equals(bcc.version())) {
            template = new Template(count, new WeakReference<>(bytes));
        }
    }

    private static boolean nativeColumn(ChunkSection[] sections, Template current) {
        return current != null && sections.length == current.count && sections[0] != null
                && EMPTY.equals(sections[0].getClass().getName()) && sections[0].isEmpty();
    }

    public static boolean consume(ByteBuf packet, ChunkSection[] sections) {
        Template current = template;
        if (!nativeColumn(sections, current) || !consumeEmpty(packet, sections, current.bytes.get())) return false;
        if (TRACE && HEADER.compareAndSet(false, true)) {
            System.getLogger("drmd").log(System.Logger.Level.INFO, "BCC empty column fast path, sections=" + sections.length);
        }
        return true;
    }

    /** On any mismatch leave the reader index untouched for the original packet decoder. */
    static boolean consumeEmpty(ByteBuf packet, Object[] sections, byte[] bytes) {
        if (bytes == null || !packet.hasArray() || packet.array() != bytes || packet.arrayOffset() != 0
                || packet.readerIndex() != 0 || packet.readableBytes() != bytes.length) return false;
        // A packet interceptor may have written into the wrapped array. Check the
        // zero block count and identical encodings without decoding each palette.
        if (sections.length == 0 || bytes.length % sections.length != 0) return false;
        int stride = bytes.length / sections.length;
        if (stride < 2 || bytes[0] != 0 || bytes[1] != 0
                || !Arrays.equals(bytes, 0, bytes.length - stride, bytes, stride, bytes.length)) return false;
        Object sentinel = sections[0];
        // Even a materialised air section may contain distinct biome data.
        for (Object section : sections) if (section != sentinel) return false;
        packet.skipBytes(bytes.length);
        return true;
    }

    /** Null asks vanilla for its normal snapshot. Keep every materialised nonempty palette. */
    public static List<PalettedContainer<BlockState>> snapshot(WorldChunk chunk,ChunkSection[] sections) {
        if (!nativeColumn(sections, template)) return null;
        var resident = CubicAvailability.borrowClientSectionIndex(chunk);
        var copy = SparseSectionSnapshot.copy(sections, sections[0], resident,
                section -> section.isEmpty() ? null : section.getBlockStateContainer().copy());
        if (TRACE && SNAPSHOT.compareAndSet(false, true)) {
            System.getLogger("drmd").log(System.Logger.Level.INFO, "BCC sparse render snapshot, sections=" + sections.length
                    + " indexed=" + (resident == null ? "fallback" : resident.cardinality()));
        }
        return copy;
    }
}
