package com.griefprevention.protection;

/** Combat tags are separate from fresh-spawn immunity. */
public final class CombatBorderSettings {
    public static final CombatBorderSettings OFF = new CombatBorderSettings(false, 15, true, true, 0.6);
    public final boolean enabled;
    public final long timeoutMillis;
    public final boolean blockTeleports;
    public final boolean showBarrier;
    public final double pushBackForce;

    public CombatBorderSettings(boolean enabled, int seconds, boolean teleports, boolean glass, double force) {
        this.enabled = enabled && seconds > 0;
        this.timeoutMillis = Math.max(0, seconds) * 1000L;
        this.blockTeleports = teleports;
        this.showBarrier = glass;
        this.pushBackForce = Double.isFinite(force) ? Math.min(4, Math.max(0, force)) : 0;
    }
}
