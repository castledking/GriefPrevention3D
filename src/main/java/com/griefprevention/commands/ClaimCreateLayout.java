package com.griefprevention.commands;

import com.griefprevention.claims.ClaimDimensions;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

final class ClaimCreateLayout
{
    private ClaimCreateLayout()
    {
    }

    static final class Bounds
    {
        private final int lesserX;
        private final int lesserZ;
        private final int greaterX;
        private final int greaterZ;

        Bounds(int lesserX, int lesserZ, int greaterX, int greaterZ)
        {
            this.lesserX = lesserX;
            this.lesserZ = lesserZ;
            this.greaterX = greaterX;
            this.greaterZ = greaterZ;
        }

        int lesserX()
        {
            return lesserX;
        }

        int lesserZ()
        {
            return lesserZ;
        }

        int greaterX()
        {
            return greaterX;
        }

        int greaterZ()
        {
            return greaterZ;
        }

        @Override
        public boolean equals(Object other)
        {
            if (this == other)
            {
                return true;
            }
            if (!(other instanceof Bounds))
            {
                return false;
            }
            Bounds bounds = (Bounds) other;
            return lesserX == bounds.lesserX
                    && lesserZ == bounds.lesserZ
                    && greaterX == bounds.greaterX
                    && greaterZ == bounds.greaterZ;
        }

        @Override
        public int hashCode()
        {
            return Objects.hash(lesserX, lesserZ, greaterX, greaterZ);
        }

        @Override
        public String toString()
        {
            return "Bounds[lesserX=" + lesserX
                    + ", lesserZ=" + lesserZ
                    + ", greaterX=" + greaterX
                    + ", greaterZ=" + greaterZ
                    + ']';
        }
    }

    static @NotNull Bounds resolveDefaultBounds(
            @NotNull GriefPrevention plugin,
            @NotNull PlayerData playerData,
            @NotNull Location playerLocation)
    {
        int sideLength = resolveDefaultSideLength(plugin, playerData);
        return fromExactSideLength(playerLocation, sideLength);
    }

    static @NotNull Bounds fromExactSideLength(@NotNull Location playerLocation, int sideLength)
    {
        int span = Math.max(1, sideLength);
        return fromDimensions(playerLocation, span, span);
    }

    static @NotNull Bounds fromDimensions(@NotNull Location playerLocation, int width, int length)
    {
        int lesserX = centeredAxisStart(playerLocation.getX(), width);
        int lesserZ = centeredAxisStart(playerLocation.getZ(), length);
        int greaterX = Math.addExact(lesserX, width - 1);
        int greaterZ = Math.addExact(lesserZ, length - 1);
        return new Bounds(lesserX, lesserZ, greaterX, greaterZ);
    }

    static int centeredAxisStart(double center, int span)
    {
        return ClaimDimensions.centeredAxisStart(center, span);
    }

    private static int resolveDefaultSideLength(
            @NotNull GriefPrevention plugin,
            @NotNull PlayerData playerData)
    {
        int sideLength = resolveMinimumSideLength(plugin);
        if (playerData.getClaims().isEmpty() && plugin.config_claims_automaticClaimsForNewPlayersRadius >= 0)
        {
            sideLength = Math.max(sideLength, radiusToDiameter(plugin.config_claims_automaticClaimsForNewPlayersRadius));
        }

        return sideLength;
    }

    private static int resolveMinimumSideLength(@NotNull GriefPrevention plugin)
    {
        int minWidth = Math.max(1, plugin.config_claims_minWidth);
        int minAreaSide = (int) Math.ceil(Math.sqrt(Math.max(1, plugin.config_claims_minArea)));
        return Math.max(minWidth, minAreaSide);
    }

    private static int radiusToDiameter(int radius)
    {
        int clampedRadius = Math.max(0, radius);
        long diameter = clampedRadius * 2L + 1L;
        return diameter > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) diameter;
    }
}
