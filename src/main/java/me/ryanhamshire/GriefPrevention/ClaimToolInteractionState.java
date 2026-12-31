package me.ryanhamshire.GriefPrevention;

import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

final class ClaimToolInteractionState
{
    private ClaimToolInteractionState()
    {
    }

    // Callers decide whether to keep the current shovel mode and editing session.
    static void clearMergeSelection(@NotNull PlayerData playerData)
    {
        playerData.claimMerging = null;
        playerData.mergeEdgeIndex = null;
        playerData.mergeSecondEdgeIndex = null;
        playerData.mergeFirstDepthPoint = null;
        playerData.mergeSecondDepthPoint = null;
    }

    static boolean shouldAttempt3DCornerSelection(@NotNull PlayerData playerData, Material clickedType)
    {
        // A solid block can be the start of a new floor one block above another
        // claim. Snapping that click to the nearby corner would select the wrong owner.
        if (playerData.shovelMode == ShovelMode.Basic3D && clickedType != Material.AIR) return false;
        return shouldAttempt3DCornerSelection(playerData);
    }

    static boolean shouldAttempt3DCornerSelection(@NotNull PlayerData playerData)
    {
        if (playerData.claimResizing != null
                || playerData.claimSubdividing != null
                || playerData.claimMerging != null
                || playerData.lastShovelLocation != null)
        {
            return false;
        }

        return playerData.shovelMode == ShovelMode.Basic
                || playerData.shovelMode == ShovelMode.Basic3D
                || playerData.shovelMode == ShovelMode.Admin
                || playerData.shovelMode == ShovelMode.Admin3D
                || playerData.shovelMode == ShovelMode.Subdivide
                || playerData.shovelMode == ShovelMode.Subdivide3D;
    }
}
