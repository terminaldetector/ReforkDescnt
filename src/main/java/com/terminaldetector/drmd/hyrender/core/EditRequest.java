package com.terminaldetector.drmd.hyrender.core;

/**
 * One owner's edit of a single 4³ cell. The masks are in the owner's local frame.
 * Retrying an operation must retain its original id and expected revision.
 */
public record EditRequest(long operationId, long expectedRevision, long removeMask, long addMask) {
    public EditRequest {
        if (operationId == 0) throw new IllegalArgumentException("Zero is reserved for an unedited cell");
        if (expectedRevision < 0) throw new IllegalArgumentException("Negative revision");
        if ((removeMask & addMask) != 0) throw new IllegalArgumentException("Conflicting cell edits");
    }
}
