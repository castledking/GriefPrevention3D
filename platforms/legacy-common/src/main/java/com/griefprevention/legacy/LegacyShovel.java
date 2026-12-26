package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.protection.BlockPoint;

import java.util.UUID;
import java.util.function.Consumer;

/** An unfinished create or corner resize. Adapters own its lifetime and the private preview. */
public final class LegacyShovel
{
    private final BlockPoint first;
    public final ClaimSnapshot resizing;
    public final boolean administrative;

    public LegacyShovel(BlockPoint first, ClaimSnapshot resizing, boolean administrative)
    {
        this.first = first;
        this.resizing = resizing;
        this.administrative = administrative;
    }

    public static boolean isResizeCorner(ClaimSnapshot claim, int x, int z)
    {
        ClaimBounds b = claim.bounds();
        return !claim.threeDimensional() && !claim.subdivision() && !b.isShaped()
                && (x == b.minX() || x == b.maxX()) && (z == b.minZ() || z == b.maxZ());
    }

    public ClaimSnapshot finish(LegacyClaims claims, UUID id, boolean admin, String world,
                                int otherX, int otherZ, Consumer<String> reply)
    {
        int x = first.x(), z = first.z();
        if (x == otherX && z == otherZ) return null;
        if (resizing != null)
        {
            ClaimBounds old = resizing.bounds();
            x = x == old.minX() ? old.maxX() : old.minX();
            z = z == old.minZ() ? old.maxZ() : old.minZ();
        }
        return claims.drawRectangle(id, admin, world, x, z, otherX, otherZ, resizing, reply);
    }
}
