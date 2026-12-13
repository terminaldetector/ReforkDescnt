package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.ThermalDrillCell;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

/** Reduce an edited cell to DH's one sample per whole block, only in BCC's detached copy.
 * The worker receives ordinary states. No world, block entity or geometry reference escapes. */
public final class CubicDhProjection {
    private CubicDhProjection() {}

    public static void apply(WorldChunk chunk, int firstCubeY, PalettedContainer<BlockState>[] copies) {
        if (!CubicAvailability.onWorldThread(chunk.getWorld()) || copies.length != 4 || (firstCubeY & 3) != 0) return;
        for (int i = 0; i < copies.length; i++) {
            var copy = copies[i];
            if (copy == null || !copy.hasAny(state -> state.getBlock() instanceof CarvedBlock)) continue;
            int baseY = (firstCubeY + i) << 4;
            int index = chunk.getSectionIndex(baseY);
            var sections = chunk.getSectionArray();
            if (index < 0 || index >= sections.length || sections[index] == null) continue;
            var live = sections[index].getBlockStateContainer();
            if (copy == live) continue;
            copies[i] = projectSection(chunk, baseY, copy, live);
        }
    }

    private static PalettedContainer<BlockState> projectSection(WorldChunk chunk, int baseY,
            PalettedContainer<BlockState> copy, PalettedContainer<BlockState> live) {
        // Only sections with a carrier are scanned. A whole column can span hundreds of
        // thousands of blocks, so never enumerate all its entities or hydrate pending tags.
        int baseX = chunk.getPos().getStartX(), baseZ = chunk.getPos().getStartZ();
        var entities = chunk.getBlockEntities();
        var pos = new BlockPos.Mutable();
        // In 1.21.1 Palette.copy can retain the original resize listener. Introducing
        // a new material into that copy could resize the *live* section. slice() gives
        // an independent palette with its own listener, prefilled with palette entry 0.
        var detached = copy.slice();
        var fill = detached.get(0, 0, 0);
        boolean changed = false;
        for (int i = 0; i < 4096; ++i) {
            int x = i & 15, y = i >>> 8, z = i >>> 4 & 15;
            var state = copy.get(x, y, z);
            if (state.getBlock() instanceof CarvedBlock && live.get(x, y, z) == state) {
                pos.set(baseX + x, baseY + y, baseZ + z);
                var sample = resolve(chunk, pos, state, entities.get(pos));
                changed |= sample != state;
                state = sample;
            }
            if (state != fill) detached.swapUnsafe(x, y, z, state);
        }
        return changed ? detached : copy;
    }

    private static BlockState resolve(WorldChunk chunk, BlockPos pos, BlockState state,
                                      net.minecraft.block.entity.BlockEntity owner) {
        BlockState source;
        long mask;
        if (owner instanceof CarvedBlockEntity cell) {
            if (cell.isRemoved() || cell.getWorld() != chunk.getWorld() || cell.thermalReadOnly()
                    || cell.getCachedState() != state || !pos.equals(cell.getPos())) return state;
            source = cell.source();
            mask = cell.mask();
        } else if (owner == null) {
            var tag = chunk.getBlockEntityNbt(pos);
            mask = pendingMask(tag, pos);
            if (mask == 0) return state;
            source = NbtHelper.toBlockState(chunk.getWorld().getRegistryManager().getWrapperOrThrow(RegistryKeys.BLOCK),
                    tag.getCompound("source"));
        } else return state;
        if (mask == 0 || source.isAir() || source.hasBlockEntity() || source.getBlock() instanceof CarvedBlock
                || !source.getFluidState().isEmpty()) return state;
        var fluid = state.getFluidState();
        // A waterlogged remnant must never create an air pocket in the distant water surface.
        if (visible(mask) && (fluid.isEmpty() || source.isOpaque())) return source;
        return fluid.isEmpty() ? Blocks.AIR.getDefaultState() : fluid.getBlockState();
    }

    /** A quarter-thick panel has little volume but can cover a full face. Retain a material
     * with majority coverage from at least one principal direction, including ceilings.
     * Per-axis projection counts each occupied ray only once. X is fastest, then Z, then Y. */
    static boolean visible(long mask) {
        int cells = Long.bitCount(mask);
        if (cells <= 8) return false;
        if (cells > 32) return true;
        long x = mask | (mask >>> 1);
        if (Long.bitCount((x | (x >>> 2)) & 0x1111111111111111L) > 8) return true;
        long z = mask | (mask >>> 4);
        if (Long.bitCount((z | (z >>> 8)) & 0x000f000f000f000fL) > 8) return true;
        long y = mask | (mask >>> 16);
        return Long.bitCount((y | (y >>> 32)) & 0xffffL) > 8;
    }

    /** Zero means no trustworthy geometry. Preserve the copied state for foreign schemas. */
    static long pendingMask(NbtCompound tag, BlockPos pos) {
        if (tag == null || !"drmd:carved".equals(tag.getString("id"))
                || !tag.contains("mask", NbtElement.LONG_TYPE)
                || !tag.contains("source", NbtElement.COMPOUND_TYPE)
                || !tag.getCompound("source").contains("Name", NbtElement.STRING_TYPE)
                || net.minecraft.util.Identifier.tryParse(tag.getCompound("source").getString("Name")) == null
                || !tag.contains("x", NbtElement.INT_TYPE) || tag.getInt("x") != pos.getX()
                || !tag.contains("y", NbtElement.INT_TYPE) || tag.getInt("y") != pos.getY()
                || !tag.contains("z", NbtElement.INT_TYPE) || tag.getInt("z") != pos.getZ()) return 0;
        if (tag.contains("hyRender")) {
            var info = tag.getCompound("hyRender");
            if (!info.contains("schema", NbtElement.INT_TYPE) || info.getInt("schema") != CellSnapshot.SCHEMA
                    || !info.contains("revision", NbtElement.LONG_TYPE) || info.getLong("revision") < 0
                    || info.getLong("revision") == Long.MAX_VALUE || !info.contains("operation", NbtElement.LONG_TYPE))
                return 0;
        }
        if (tag.contains("thermalDrill") && ThermalDrillCell.read(tag.get("thermalDrill")).isEmpty()) return 0;
        return tag.getLong("mask");
    }
}
