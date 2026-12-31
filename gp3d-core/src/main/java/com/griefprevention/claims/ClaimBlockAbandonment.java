package com.griefprevention.claims;

/** Applies Bukkit's configured claim-block loss when a top-level claim is abandoned. */
public final class ClaimBlockAbandonment
{
    private ClaimBlockAbandonment()
    {
    }

    public static int accruedPenalty(int claimArea, double returnRatio)
    {
        return accruedPenalty((long) claimArea, returnRatio);
    }

    public static int accruedPenalty(long cost, double returnRatio)
    {
        return (int) Math.ceil(cost * (1.0D - returnRatio));
    }

    public static int accruedAfterAbandonment(
            int accruedClaimBlocks,
            int claimArea,
            double returnRatio)
    {
        return accruedAfterAbandonment(accruedClaimBlocks, (long) claimArea, returnRatio);
    }

    public static int accruedAfterAbandonment(int accruedClaimBlocks, long cost, double returnRatio)
    {
        long updated = (long) accruedClaimBlocks - accruedPenalty(cost, returnRatio);
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, updated));
    }
}
