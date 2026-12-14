package com.terminaldetector.drmd.world.contraption;

import net.minecraft.util.math.BlockPos;

import java.util.HashSet;
import java.util.Set;

/**
 * Encodable prefix of a connected support traversal. The first rejected cell
 * closes this section permanently, even if later neighbours would fit its box:
 * their only link may run through the rejected part. A double-height door
 * reserves both positions at first sight so the boundary can't cut its hinge.
 */
final class SupportSection {
    private int minX, minY, minZ, maxX, maxY, maxZ, count;
    private final int maxCells;
    private boolean closed;
    private Set<BlockPos> pending;

    SupportSection() { this(BlockBodyEntity.MAX_BLOCKS); }

    SupportSection(int maxCells) {
        if (maxCells < 2 || maxCells > BlockBodyEntity.MAX_BLOCKS)
            throw new IllegalArgumentException("Invalid support section budget");
        this.maxCells = maxCells;
    }

    /** Each distinct position is offered once. Paired cells share X and Z. */
    boolean admit(BlockPos p, BlockPos mate) {
        if (pending != null && pending.remove(p)) return true;
        if (closed) return false;
        int low = mate == null ? p.getY() : Math.min(p.getY(), mate.getY());
        int high = mate == null ? p.getY() : Math.max(p.getY(), mate.getY());
        if (count == 0) {
            minX = maxX = p.getX();
            minY = low;
            maxY = high;
            minZ = maxZ = p.getZ();
        } else {
            minX = Math.min(minX,p.getX()); maxX = Math.max(maxX,p.getX());
            minY = Math.min(minY,low); maxY = Math.max(maxY,high);
            minZ = Math.min(minZ,p.getZ()); maxZ = Math.max(maxZ,p.getZ());
        }
        count += mate == null ? 1 : 2;
        int edge = BlockBodyEntity.MAX_ASSEMBLY_EDGE;
        closed = count > maxCells || maxX-minX >= edge || maxY-minY >= edge || maxZ-minZ >= edge;
        if (closed) return false;
        if (mate != null) {
            if (pending == null) pending = new HashSet<>();
            pending.add(mate);
        }
        return true;
    }
}
