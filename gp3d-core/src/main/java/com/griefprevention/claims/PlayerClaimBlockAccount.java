package com.griefprevention.claims;

import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * Applies upstream claim-block arithmetic to the shared claim graph.
 *
 * <p>Accrued, personal bonus, and permission-group bonus blocks are entitlements. Remaining blocks
 * are derived by subtracting the current price of the player's top-level claims. Subdivisions
 * consume no additional blocks.</p>
 */
public final class PlayerClaimBlockAccount
{
    private final @NotNull UUID ownerId;
    private final int accruedClaimBlocks;
    private final int bonusClaimBlocks;
    private final int groupBonusClaimBlocks;

    public PlayerClaimBlockAccount(
            @NotNull UUID ownerId,
            int accruedClaimBlocks,
            int bonusClaimBlocks,
            int groupBonusClaimBlocks)
    {
        this.ownerId = ownerId;
        this.accruedClaimBlocks = accruedClaimBlocks;
        this.bonusClaimBlocks = bonusClaimBlocks;
        this.groupBonusClaimBlocks = groupBonusClaimBlocks;
    }

    public @NotNull ClaimBlockBalance balance(@NotNull Iterable<ClaimSnapshot> claims)
    {
        return balance(claims, true);
    }

    public @NotNull ClaimBlockBalance balance(@NotNull Iterable<ClaimSnapshot> claims, boolean use2DCost)
    {
        int totalEntitlement;
        try
        {
            totalEntitlement = Math.addExact(
                    Math.addExact(this.accruedClaimBlocks, this.bonusClaimBlocks),
                    this.groupBonusClaimBlocks
            );
        }
        catch (ArithmeticException exception)
        {
            totalEntitlement = Integer.MAX_VALUE;
        }

        long spent = 0L;
        for (ClaimSnapshot claim : claims)
        {
            if (!this.ownerId.equals(claim.ownerId())) continue;
            long cost = ClaimBlockCost.of(claim, use2DCost);
            // No larger total can be represented by the int balance API.
            if (cost > (long) totalEntitlement - Integer.MIN_VALUE - spent)
            {
                int capped = (int) Math.min(Integer.MAX_VALUE, spent + Math.min(cost, Integer.MAX_VALUE));
                // Preserve the legacy subtraction overflow result for footprint accounts.
                return new ClaimBlockBalance(totalEntitlement, capped, use2DCost ? 0 : -Integer.MAX_VALUE);
            }
            spent += cost;
        }
        return new ClaimBlockBalance(totalEntitlement, (int) Math.min(Integer.MAX_VALUE, spent),
                (int) (totalEntitlement - spent));
    }
}
