package com.terminaldetector.drmd.weapon.projectile;

/** Visible nose band, rear fins and item icon for the launched secondary bank. */
public enum MissileAppearance {
    CONCUSSION("concussion", 0xff8844, 1.00f),
    HOMING("homing", 0x76cc4f, .95f),
    SMART("smart_missile", 0xb986e9, 1.10f),
    MEGA("mega_missile", 0xe55643, 1.30f),
    FLASH("flash", 0xffdd72, .90f),
    GUIDED("guided", 0x53cde6, .95f),
    MERCURY("mercury", 0x92b1ef, .80f),
    EARTHSHAKER("earthshaker", 0xde6e86, 1.32f),
    DUAL("rockets", 0xd3a158, .92f),
    HEAVY("frag", 0xf38c6f, 1.21f);

    private static final MissileAppearance[] PROFILES = values();
    private final String itemSuffix;
    private final int rgb;
    private final float width;

    MissileAppearance(String itemSuffix, int rgb, float width) {
        this.itemSuffix = itemSuffix;
        this.rgb = rgb;
        this.width = width;
    }

    public String itemPath() { return "weapon_d6_" + itemSuffix; }
    public int rgb() { return rgb; }
    public float width() { return width; }

    public static MissileAppearance fromColor(int rgb) {
        for (MissileAppearance profile : PROFILES) {
            if (profile.rgb == rgb) return profile;
        }
        return CONCUSSION;
    }
}
