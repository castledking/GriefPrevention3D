package me.ryanhamshire.GriefPrevention;

import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** The two-click shovel interaction shared by the dispatcher and the Bukkit fallback. */
final class ClaimMergeInteraction
{
    private ClaimMergeInteraction()
    {
    }

    static void handle(@NotNull DataStore dataStore, @NotNull Player player,
                       @NotNull PlayerData playerData, @NotNull Block clickedBlock)
    {
        Claim clickedClaim = dataStore.getClaimAt(clickedBlock.getLocation(), true, playerData.lastClaim);
        while (clickedClaim != null && clickedClaim.parent != null)
        {
            clickedClaim = clickedClaim.parent;
        }

        boolean firstClick = playerData.claimMerging == null;
        if (clickedClaim == null)
        {
            GriefPrevention.sendMessage(player, TextMode.Err, firstClick
                    ? "Click on a claim boundary to begin merging."
                    : "Click on a claim to merge with the first claim.");
            return;
        }

        if (!firstClick && clickedClaim.getID().equals(playerData.claimMerging.getID()))
        {
            GriefPrevention.sendMessage(player, TextMode.Err, "Cannot merge a claim with itself.");
            return;
        }

        Supplier<String> noEditReason = clickedClaim.checkPermission(player, ClaimPermission.Edit, null);
        if (noEditReason != null)
        {
            GriefPrevention.sendMessage(player, TextMode.Err, noEditReason.get());
            return;
        }

        // Four-corner claims always merge to a bounding rectangle, even with shaped metadata.
        boolean requiresNib = clickedClaim.getBoundaryPolygon().corners().size() != 4;
        Integer edgeIndex = requiresNib ? resolveClickedEdge(clickedClaim, clickedBlock) : null;
        if (requiresNib && edgeIndex == null)
        {
            GriefPrevention.sendMessage(player, TextMode.Err, "Click on a claim boundary edge to select it for merging.");
            return;
        }

        if (firstClick)
        {
            playerData.mergeEdgeIndex = edgeIndex;
            playerData.mergeFirstDepthPoint = edgeIndex == null
                    ? null
                    : resolveMergeDepthPoint(player, clickedClaim, clickedBlock);
            playerData.mergeSecondEdgeIndex = null;
            playerData.mergeSecondDepthPoint = null;
            playerData.claimMerging = clickedClaim;

            BoundaryVisualization.visualizeClaim(player, clickedClaim,
                    clickedClaim.isAdminClaim() ? VisualizationType.ADMIN_CLAIM : VisualizationType.CLAIM);
            Set<Claim> nearbyClaims = dataStore.getNearbyClaims(player.getLocation());
            if (!nearbyClaims.isEmpty())
            {
                BoundaryVisualization.mergeNearbyClaims(player, nearbyClaims);
            }
            GriefPrevention.sendMessage(player, TextMode.Instr, "First claim selected. Right click the second claim to finish the merge.");
            return;
        }

        // Record the second nib before sizing the corridor from both ends.
        playerData.mergeSecondEdgeIndex = edgeIndex;
        playerData.mergeSecondDepthPoint = edgeIndex == null
                ? null
                : resolveMergeDepthPoint(player, clickedClaim, clickedBlock);
        dataStore.mergeClaims(player, playerData, playerData.claimMerging, clickedClaim, playerData.mergeEdgeIndex);
    }

    private static @Nullable Integer resolveClickedEdge(@NotNull Claim claim, @NotNull Block clickedBlock)
    {
        OrthogonalPoint2i point = new OrthogonalPoint2i(clickedBlock.getX(), clickedBlock.getZ());
        List<Integer> edgeMatches = claim.getBoundaryPolygon().edgeIndexesContainingInteriorPoint(point);
        return edgeMatches.size() == 1 ? edgeMatches.get(0) : null;
    }

    private static @NotNull OrthogonalPoint2i resolveMergeDepthPoint(
            @NotNull Player player, @NotNull Claim claim, @NotNull Block clickedBlock)
    {
        OrthogonalPoint2i playerPoint = new OrthogonalPoint2i(
                player.getLocation().getBlockX(), player.getLocation().getBlockZ());
        if (claim.getBoundaryPolygon().containsCell(playerPoint.x(), playerPoint.z()))
        {
            return playerPoint;
        }

        // From outside the claim the clicked block is the only depth signal.
        return new OrthogonalPoint2i(clickedBlock.getX(), clickedBlock.getZ());
    }
}
