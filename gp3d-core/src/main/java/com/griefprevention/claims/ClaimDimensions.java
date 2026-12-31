package com.griefprevention.claims;

/** Inclusive dimensions for rectangular main claims, independent of a server's coordinate types. */
public final class ClaimDimensions
{
    public static final int DEFAULT_MINIMUM_3D = 5;

    private ClaimDimensions() {}

    /** Fit the requested height inside inclusive world limits, keeping the anchor inside the claim. */
    public static int implicitBottom(int anchorY, int height, int minY, int maxY, boolean centered)
    {
        if (height <= 0 || anchorY < minY || anchorY > maxY || height > (long) maxY - minY + 1)
            throw new IllegalArgumentException("Claim does not fit the allowed height range");
        long preferred = centered ? (long) anchorY - height / 2 : anchorY;
        return (int) Math.max(minY, Math.min(preferred, (long) maxY - height + 1));
    }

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
