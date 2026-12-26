package com.griefprevention.legacy;

import com.griefprevention.protection.BlockPoint;

/** Ray traversal shared by legacy clients that send a use-in-air packet outside placement reach. */
public final class LegacyTarget
{
    // Exact compass bearings still have tiny sine/cosine residuals.
    private static final double EPSILON = 1.0e-10;

    private LegacyTarget() {}

    public interface Blocks
    {
        /** Return the numeric block ID, or -1 to stop at a world edge or unloaded chunk. */
        int type(int x, int y, int z);
    }

    /** Walk each voxel once, starting at the player's eyes with a unit look vector. */
    public static BlockPoint trace(Blocks blocks, int distance, double ex, double ey, double ez,
                                   double dx, double dy, double dz)
    {
        if (!Double.isFinite(ex) || !Double.isFinite(ey) || !Double.isFinite(ez)
                || !Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) return null;
        int x = (int) Math.floor(ex), y = (int) Math.floor(ey), z = (int) Math.floor(ez);
        double tx = boundary(ex, x, dx), ty = boundary(ey, y, dy), tz = boundary(ez, z, dz);
        while (true)
        {
            switch (blocks.type(x, y, z))
            {
                case -1: return null;
                // Match the pre-tag Paper tool's transparent blocks.
                case 0: case 8: case 9: case 10: case 11: case 31: case 32: case 51: case 78: break;
                default: return new BlockPoint(x, y, z);
            }
            double next = Math.min(tx, Math.min(ty, tz));
            if (next > distance) return null;
            if (tx <= next + EPSILON) { x += dx > 0 ? 1 : -1; tx += Math.abs(1 / dx); }
            if (ty <= next + EPSILON) { y += dy > 0 ? 1 : -1; ty += Math.abs(1 / dy); }
            if (tz <= next + EPSILON) { z += dz > 0 ? 1 : -1; tz += Math.abs(1 / dz); }
        }
    }

    private static double boundary(double eye, int block, double direction)
    {
        if (Math.abs(direction) < EPSILON) return Double.POSITIVE_INFINITY;
        return ((direction > 0 ? block + 1 : block) - eye) / direction;
    }
}
