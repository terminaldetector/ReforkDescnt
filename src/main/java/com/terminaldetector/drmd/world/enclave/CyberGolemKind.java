package com.terminaldetector.drmd.world.enclave;

import net.minecraft.util.Identifier;

/** Village technology is resolved once, never from the golem's current position on reload. */
public enum CyberGolemKind {
    SCOUT("scout", 40, 1),
    WARDEN("warden", 100, 2),
    ARCHON("archon", 180, 3);

    public final String id;
    public final int bonusHealth, tech;
    final Identifier marker;
    public final String tag;

    CyberGolemKind(String id, int bonusHealth, int tech) {
        this.id = id;
        this.bonusHealth = bonusHealth;
        this.tech = tech;
        marker = Identifier.of("drmd", "golem/" + id);
        tag = "drmd.golem." + id;
    }

    public static CyberGolemKind forTech(int tech) {
        return switch (tech) {
            case 1 -> SCOUT;
            case 2 -> WARDEN;
            case 3, 4 -> ARCHON;
            default -> null;
        };
    }
}
