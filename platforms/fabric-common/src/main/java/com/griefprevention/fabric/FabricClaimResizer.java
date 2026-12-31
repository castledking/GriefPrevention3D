package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimDimensions;
import com.griefprevention.claims.ClaimPlacement;
import com.griefprevention.claims.ClaimToolSettings;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.fabric.FabricDenialFeedback.TextMode;
import com.griefprevention.messages.MessageKey;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Gives a claim a new outline with the golden shovel's checks and messages, for the shovel and for
 * {@code /scrollresize} alike, as Paper's {@code resizeClaimWithChecks} serves both.
 */
final class FabricClaimResizer
{
    private final FabricClaimRepository claims;
    private final FabricFakeBlockVisualization visualization;
    private final FabricDenialFeedback feedback;
    private final FabricSettings settings;

    FabricClaimResizer(
            @NotNull FabricClaimRepository claims,
            @NotNull FabricFakeBlockVisualization visualization,
            @NotNull FabricDenialFeedback feedback,
            @NotNull FabricSettings settings)
    {
        this.claims = claims;
        this.visualization = visualization;
        this.feedback = feedback;
        this.settings = settings;
    }

    /** Player main claims only. Admin claims and subdivisions have their own rules. */
    static @Nullable MessageKey creationDenial(boolean volume, long height, ClaimToolSettings settings)
    {
        if (!volume) return settings.allowBasicClaims() ? null : MessageKey.BASIC_CLAIMS_DISABLED;
        int maximum = settings.maximum3DClaimHeight();
        return maximum > 0 && height > maximum ? MessageKey.MAXIMUM_3D_CLAIM_HEIGHT : null;
    }

    /** Old claims can give space back even if the new size still exceeds a stricter limit. */
    static @Nullable MessageKey resizeDenial(ClaimSnapshot current, ClaimBounds bounds, ClaimToolSettings settings)
    {
        if (current.adminClaim() || current.parentId() != null || current.subdivision()) return null;
        MessageKey denied = creationDenial(current.threeDimensional(),
                (long) bounds.maxY() - bounds.minY() + 1, settings);
        if (denied == null) return null;
        return ClaimPlacement.fitsInParent(current, bounds, current.threeDimensional()) ? null : denied;
    }

    static boolean checkVolumeSize(ServerPlayer player, ServerLevel level, ClaimBounds bounds,
                                   ClaimToolSettings settings, FabricDenialFeedback feedback)
    {
        if (bounds.minY() < level.getMinY() || bounds.maxY() > level.getMaxY())
        {
            feedback.sendError(player, MessageKey.CLAIM_DIMENSIONS_OUT_OF_BOUNDS);
            return false;
        }
        int minimum = settings.minimum3DClaimSize();
        if (!ClaimDimensions.meetsMinimum(bounds.xLength(), bounds.zLength(), bounds.yHeight(), minimum))
        {
            feedback.sendError(player, MessageKey.MINIMUM_3D_CLAIM_SIZE, String.valueOf(minimum));
            return false;
        }
        return true;
    }

    /**
     * @param shownAt the block whose height the outline is drawn at
     * @return true when the resize is over, because the claim took the new outline or no longer
     *         exists; false when it was refused and the player may try another outline
     */
    boolean resize(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            long claimId,
            @NotNull ClaimBounds bounds,
            @NotNull BlockPos shownAt)
    {
        // The minimum size is for claims; subdivisions may be any size, as on Paper.
        ClaimSnapshot resizing = this.claims.claimById(claimId);
        MessageKey denied = resizing == null ? null : resizeDenial(resizing, bounds, this.settings.tools());
        if (denied != null)
        {
            this.feedback.sendError(player, denied, String.valueOf(this.settings.tools().maximum3DClaimHeight()));
            return false;
        }
        boolean subdivision = resizing != null && resizing.parentId() != null;
        boolean minimumsBypassed = resizing != null && resizing.adminClaim()
                || this.claims.hasPermission(player, FabricPermissionDefaults.ADMIN_CLAIMS);
        int minimumWidth = this.settings.tools().minimumWidth();
        boolean volume = !subdivision && resizing != null && resizing.threeDimensional() && !resizing.adminClaim();
        if (volume)
        {
            if (!FabricClaimModes.checkPlayerVolume(player, this.claims, this.settings.tools(), this.feedback)
                    || !checkVolumeSize(player, level, bounds, this.settings.tools(), this.feedback)) return false;
        }
        else if (!subdivision && bounds.isShaped() && !minimumsBypassed)
        {
            com.griefprevention.claims.ShapedClaimSettings shaped = this.settings.tools().shaped();
            int previousArea = resizing == null ? 0 : resizing.bounds().area();
            com.griefprevention.claims.ShapedClaimSettings.Shortfall shortfall = shaped.resizeShortfall(
                    bounds.polygon(), minimumWidth, this.settings.tools().minimumArea(), previousArea);
            if (shortfall != null)
            {
                if (shortfall.rule() == com.griefprevention.claims.ShapedClaimSettings.Shortfall.Rule.TOO_NARROW)
                {
                    this.visualization.visualizeInitializeBounds(player, level, bounds, shownAt);
                    this.feedback.sendError(player, MessageKey.RESIZE_CLAIM_TOO_NARROW,
                            String.valueOf(shortfall.minimum()));
                    return false;
                }
                this.visualization.visualizeInitializeBounds(player, level, bounds, shownAt);
                this.feedback.sendError(player, MessageKey.RESIZE_CLAIM_INSUFFICIENT_AREA,
                        String.valueOf(shortfall.minimum()));
                return false;
            }
        }
        else if (!subdivision && !bounds.isShaped()
                && (bounds.xLength() < minimumWidth || bounds.zLength() < minimumWidth))
        {
            this.visualization.visualizeInitializeBounds(player, level, bounds, shownAt);
            this.feedback.sendError(player, MessageKey.RESIZE_CLAIM_TOO_NARROW, String.valueOf(minimumWidth));
            return false;
        }
        int minimumArea = this.settings.tools().minimumArea();
        if (!volume && !subdivision && !bounds.isShaped() && bounds.area() < minimumArea)
        {
            this.visualization.visualizeInitializeBounds(player, level, bounds, shownAt);
            this.feedback.sendError(player, MessageKey.RESIZE_CLAIM_INSUFFICIENT_AREA, String.valueOf(minimumArea));
            return false;
        }

        try
        {
            FabricClaimRepository.UpdateClaimResult result = this.claims.updateClaimBounds(claimId, bounds, player);
            if (result.isMissing())
            {
                this.visualization.clear(player);
                return true;
            }
            if (result.hasInsufficientClaimBlocks())
            {
                this.visualization.visualizeInitializeBounds(player, level, bounds, shownAt, volume);
                this.feedback.sendError(
                        player,
                        MessageKey.RESIZE_NEED_MORE_BLOCKS,
                        String.valueOf(result.blocksNeeded()));
                return false;
            }
            FabricClaimRepository.PlacementProblem problem = result.placementProblem();
            if (problem != null)
            {
                ClaimSnapshot conflicting = result.overlappingClaim();
                this.visualization.visualizeConflictBounds(
                        player, level, conflicting == null ? bounds : conflicting.bounds(), shownAt,
                        conflicting == null ? volume : conflicting.threeDimensional());
                this.feedback.sendError(player, placementMessage(problem, MessageKey.RESIZE_FAIL_OVERLAP_SUBDIVISION));
                return false;
            }
            ClaimSnapshot updated = result.updatedClaim();
            if (updated == null)
            {
                ClaimSnapshot overlapping = result.overlappingClaim();
                this.visualization.visualizeConflictBounds(
                        player, level, overlapping == null ? bounds : overlapping.bounds(), shownAt,
                        overlapping == null ? volume : overlapping.threeDimensional());
                this.feedback.sendError(player, MessageKey.RESIZE_FAIL_OVERLAP);
                return false;
            }

            reportResized(player, level, updated, result.remainingBlocks(), shownAt);
            return true;
        }
        catch (IOException e)
        {
            player.sendSystemMessage(Component.literal("Could not save resized claim: " + e.getMessage()), true);
            return false;
        }
    }

    private void reportResized(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimSnapshot updated,
            @Nullable Integer remaining,
            @NotNull BlockPos shownAt)
    {
        // An administrative claim costs nothing, so report the resizer's own balance, as Paper does.
        if (remaining == null)
        {
            try
            {
                remaining = this.claims.claimBlockBalance(player.getUUID()).remaining();
            }
            catch (IOException e)
            {
                player.sendSystemMessage(Component.literal("Could not read your claim blocks: " + e.getMessage()), true);
            }
        }
        if (remaining != null)
        {
            this.feedback.send(player, TextMode.SUCCESS, MessageKey.CLAIM_RESIZE_SUCCESS, String.valueOf(remaining));
        }
        this.visualization.visualizeClaim(player, level, updated, shownAt);
    }

    /** @return why a subdivision cannot take these bounds; {@code overlap} names the overlap in the caller's terms */
    static @NotNull MessageKey placementMessage(
            @NotNull FabricClaimRepository.PlacementProblem problem,
            @NotNull MessageKey overlap)
    {
        switch (problem)
        {
            case OUTSIDE_PARENT:
                return MessageKey.RESIZE_FAIL_SUBDIVISION_EXCEEDS_PARENT;
            case OVERLAPS_SIBLING:
                return overlap;
            case EXCLUDES_SUBDIVISION:
                return MessageKey.RESIZE_FAIL_SUBDIVISION;
            default:
                throw new IllegalArgumentException("Unknown placement problem: " + problem);
        }
    }
}
