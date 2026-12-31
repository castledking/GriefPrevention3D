package com.griefprevention.claims;

/** Inclusive dimensions for rectangular main claims, independent of a server's coordinate types. */
public final class ClaimDimensions
{
    public static final int DEFAULT_MINIMUM_3D = 5;

    private ClaimDimensions() {}

    /** Even spans use the player's fractional position to choose which side gets the extra block. */
    public static int centeredAxisStart(double center, int span)
    {
        return Math.toIntExact(Math.round(center - Math.max(1, span) / 2.0D));
    }

    public static ClaimBounds centered(double x, double z, int width, int length, int minY, int maxY)
    {
        if (width <= 0 || length <= 0 || minY > maxY)
            throw new IllegalArgumentException("Expected positive dimensions and ordered heights");
        int startX = centeredAxisStart(x, width);
        int startZ = centeredAxisStart(z, length);
        return ClaimBounds.rectangle(startX, minY, startZ,
                Math.addExact(startX, width - 1), maxY, Math.addExact(startZ, length - 1));
    }

    public static boolean meetsMinimum(long width, long length, long height, int minimum)
    {
        return width >= minimum && length >= minimum && height >= minimum;
    }
}
