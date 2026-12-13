package com.terminaldetector.drmd.hyrender.core;

/**
 * Immutable occupancy of a block. The original quarter-cell lattice stores X in
 * the low two bits of the index, followed by Z, then Y. No per-voxel objects.
 * The owner serializes edits and publishes this value with its material and shape data.
 */
public record CellSnapshot(long mask, long revision, long lastOperation) {
    public static final int SCHEMA = 1;

    public CellSnapshot {
        if (revision < 0) throw new IllegalArgumentException("Negative revision");
    }

    /** The platform owns the enclosing save format and retains unknown versions. */
    public static CellSnapshot restore(int schema, long mask, long revision, long lastOperation) {
        return switch (schema) {
            case 0 -> new CellSnapshot(mask, 0, 0);
            case SCHEMA -> new CellSnapshot(mask, revision, lastOperation);
            default -> throw new IllegalArgumentException("Unsupported cell schema " + schema);
        };
    }

    /** Cell-local id for a new synchronous edit. A retry must reuse the original request. */
    public long nextOperation() {
        return lastOperation == Long.MAX_VALUE || lastOperation == -1 ? 1 : lastOperation + 1;
    }

    /** Unchanged identity means there is no edit to publish or charge to a budget. */
    public CellSnapshot submit(EditRequest request) {
        if (request.expectedRevision() != revision || request.operationId() == lastOperation) return this;
        long updated = (mask & ~request.removeMask()) | request.addMask();
        return updated == mask ? this : new CellSnapshot(updated, Math.incrementExact(revision), request.operationId());
    }

    /** Synchronous replacement by the owning adapter, retaining the last event receipt. */
    public CellSnapshot replace(long newMask) {
        return newMask == mask ? this : new CellSnapshot(newMask, Math.incrementExact(revision), lastOperation);
    }

    /** Material or surface metadata changed while occupancy stayed the same. */
    public CellSnapshot touch() {
        return new CellSnapshot(mask, Math.incrementExact(revision), lastOperation);
    }

    /**
     * Propose a split in the original frame. The caller commits both parts together.
     * A missed or replayed cut yields an empty fragment, even if the requested volume
     * includes cells that have already been transferred elsewhere.
     */
    public Detachment detach(EditRequest cut) {
        if (cut.addMask() != 0) throw new IllegalArgumentException("Detachment cannot add matter");
        CellSnapshot remainder = submit(cut);
        return new Detachment(remainder, mask & ~remainder.mask);
    }

    public record Detachment(CellSnapshot remainder, long detachedMask) {
        public Detachment {
            if ((remainder.mask & detachedMask) != 0) throw new IllegalArgumentException("Overlapping fragments");
        }

        public double detachedVolume() {
            return Long.bitCount(detachedMask) / (double) Long.SIZE;
        }
    }
}
