package com.griefprevention.claims;

/** Claim-block prices are separate from the footprint used for protection and spatial queries. */
public final class ClaimBlockCost
{
    private ClaimBlockCost() {}

    public static long of(ClaimSnapshot claim, boolean use2DCost)
    {
        if (claim.adminClaim() || claim.parentId() != null || claim.subdivision()) return 0;
        return of(claim.bounds(), claim.threeDimensional(), use2DCost);
    }

    /** Price a proposed player main claim. Both endpoints of every axis are included. */
    public static long of(ClaimBounds bounds, boolean threeDimensional, boolean use2DCost)
    {
        try
        {
            long footprint = bounds.isShaped() ? bounds.area() : Math.multiplyExact(
                    (long) bounds.maxX() - bounds.minX() + 1,
                    (long) bounds.maxZ() - bounds.minZ() + 1);
            if (!threeDimensional || use2DCost) return footprint;
            return Math.multiplyExact(footprint, (long) bounds.maxY() - bounds.minY() + 1);
        }
        catch (ArithmeticException overflow)
        {
            // A request beyond the account range must never wrap into an affordable price.
            return Long.MAX_VALUE;
        }
    }

    public static long missing(long cost, int remaining)
    {
        if (cost <= remaining) return 0;
        if (remaining < 0 && cost > Long.MAX_VALUE + remaining) return Long.MAX_VALUE;
        return cost - remaining;
    }

    /** Clamp only the final result for int-based balances and their negated deficit messages. */
    public static int remainingAfterResize(int remaining, long before, long after)
    {
        long change = before - after;
        if (change > (long) Integer.MAX_VALUE - remaining) return Integer.MAX_VALUE;
        if (change < (long) -Integer.MAX_VALUE - remaining) return -Integer.MAX_VALUE;
        return (int) (remaining + change);
    }
}
